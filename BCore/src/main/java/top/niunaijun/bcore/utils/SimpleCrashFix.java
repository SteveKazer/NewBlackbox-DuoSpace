package top.niunaijun.bcore.utils;

import android.content.Context;
import android.os.Build;

import java.io.File;

import top.niunaijun.bcore.BlackBoxCore;
import top.niunaijun.bcore.app.BActivityThread;
import top.niunaijun.bcore.core.GmsCore;

/**
 * 全局崩溃兜底（移植自 ALEX5402/NewBlackbox v4.0.0 的 SimpleCrashFix + StackTraceFilter）。
 *
 * <p>上游 BlackBoxCore 静态初始化里装了一整套崩溃防护，其中真正有实效的是：
 * <ol>
 *   <li>全局 UncaughtExceptionHandler 白名单吞崩溃：NullContext / GMS / WebView /
 *       AttributionSource / SocialMedia 五类已知由分身环境触发的崩溃直接吞掉，
 *       应用继续运行而不是闪退（钉钉/云闪付能进的关键）。</li>
 *   <li>堆栈脱敏：非白名单崩溃在交给原 handler 之前，滤掉堆栈里
 *       xposed / epic / virtual / blackbox / hook 等敏感帧（反检测）。</li>
 *   <li>WebView 数据目录按 userId 隔离：修复多开下 WebView
 *       "data directory" 冲突崩溃。</li>
 * </ol>
 *
 * <p>上游其余防护类（DexCrashPrevention / NativeCrashPrevention / CrashMonitor /
 * ContextWrapperHook）经反编译确认基本是统计与空操作 recovery（attemptRecovery
 * 全部 return true），未移植。
 */
public class SimpleCrashFix {
    private static final String TAG = "SimpleCrashFix";

    private static boolean sIsInstalled = false;

    public static void installSimpleFix() {
        if (sIsInstalled) {
            return;
        }
        sIsInstalled = true;
        try {
            installGlobalExceptionHandler();
        } catch (Throwable t) {
            Slog.e(TAG, "Failed to install global exception handler: " + t.getMessage());
        }
        // 注意：这里不能调 applyWebViewDataDirFix() —— installSimpleFix 在
        // BlackBoxCore 静态初始化里执行，期间访问 BActivityThread 会触发其类初始化，
        // 而 BActivityThread.<init> 依赖 BlackBoxCore.get()（此时 sBlackBoxCore 尚未
        // 赋值）→ NPE → BActivityThread 初始化失败 → 之后全部 NoClassDefFoundError，
        // server(:black) 进程启动即崩、无限重启（v0.3.18 的教训）。
        // WebView 修复改由 BActivityThread.handleBindApplication 调用。
    }

    private static void installGlobalExceptionHandler() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable th) {
                if (isNullContextCrash(th)) {
                    Slog.w(TAG, "Caught null context crash, preventing crash: " + th.getMessage());
                    record("Caught/NullContext", th);
                    return;
                }
                if (isGooglePlayServicesCrash(th)) {
                    Slog.w(TAG, "Caught Google Play Services crash, preventing crash: " + th.getMessage());
                    record("Caught/GMS", th);
                    return;
                }
                if (isWebViewCrash(th)) {
                    Slog.w(TAG, "Caught WebView crash, preventing crash: " + th.getMessage());
                    record("Caught/WebView", th);
                    return;
                }
                if (isAttributionSourceCrash(th)) {
                    Slog.w(TAG, "Caught AttributionSource crash, preventing crash: " + th.getMessage());
                    record("Caught/Attribution", th);
                    return;
                }
                if (isSocialMediaAppCrash(th)) {
                    Slog.w(TAG, "Caught social media app crash, preventing crash: " + th.getMessage());
                    record("Caught/SocialMedia", th);
                    return;
                }
                // 非白名单崩溃：先做堆栈脱敏（滤掉 xposed/hook/virtual 等敏感帧），
                // 再交给原 handler 正常上报退出
                try {
                    StackTraceElement[] filtered = filterStackTrace(th.getStackTrace());
                    if (filtered != null) {
                        th.setStackTrace(filtered);
                    }
                } catch (Throwable ignored) {
                }
                if (previous != null) {
                    previous.uncaughtException(thread, th);
                }
            }
        });
        Slog.d(TAG, "Global exception handler installed");
    }

    /** 白名单崩溃计入引擎错误日志（诊断导出里可见），失败静默。 */
    private static void record(String category, Throwable th) {
        try {
            BlackBoxCore.get().recordEngineError("CRASH CAUGHT (" + category + "): " + th.getMessage());
        } catch (Throwable ignored) {
        }
    }

    /** StackTraceFilter：滤掉暴露分身/hook 框架的堆栈帧。 */
    private static StackTraceElement[] filterStackTrace(StackTraceElement[] trace) {
        if (trace == null) {
            return null;
        }
        int keep = 0;
        for (StackTraceElement e : trace) {
            if (!isSuspicious(e.getClassName())) {
                keep++;
            }
        }
        if (keep == trace.length) {
            return trace;
        }
        StackTraceElement[] out = new StackTraceElement[keep];
        int i = 0;
        for (StackTraceElement e : trace) {
            if (!isSuspicious(e.getClassName())) {
                out[i++] = e;
            }
        }
        return out;
    }

    private static boolean isSuspicious(String className) {
        String lower = className.toLowerCase();
        return lower.contains("xposed") || lower.contains("epic") || lower.contains("virtual")
                || lower.contains("blackbox") || lower.contains("bcore") || lower.contains("hook");
    }

    /**
     * WebView 数据目录按 userId 隔离，防多开 WebView "data directory" 崩溃。
     *
     * <p>必须在 vApp 进程 bindApplication 阶段调用（BlackBoxCore 类初始化
     * 完成之后），禁止在 BlackBoxCore 静态初始化中调用——会触发
     * BActivityThread 循环类初始化导致 server 进程启动即崩。
     */
    public static void applyWebViewDataDirFix() {
        String appPkg = BActivityThread.getAppPackageName();
        if (appPkg == null) {
            return; // 宿主进程不做处理
        }
        Context context = BlackBoxCore.getContext();
        if (context == null) {
            return;
        }
        String dir = context.getApplicationInfo().dataDir + "/webview_" + BActivityThread.getUserId();
        File file = new File(dir);
        if (!file.exists()) {
            file.mkdirs();
        }
        System.setProperty("webview.data.dir", dir);
        System.setProperty("webview.cache.dir", dir + "/cache");
        System.setProperty("webview.cookies.dir", dir + "/cookies");
        Slog.d(TAG, "WebView data dir set to " + dir + " (android " + Build.VERSION.RELEASE + ")");
    }

    // ---------------- 白名单判定（照搬上游实现） ----------------

    private static boolean isNullContextCrash(Throwable th) {
        if (th == null) {
            return false;
        }
        String message = th.getMessage();
        if (message != null) {
            return message.contains("Context") || message.contains("context")
                    || message.contains("getResources") || message.contains("getPackageManager")
                    || message.contains("getClassLoader");
        }
        StackTraceElement[] stackTrace = th.getStackTrace();
        if (stackTrace != null) {
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();
                String methodName = element.getMethodName();
                if (className.contains("Context") || className.contains("ContextWrapper")
                        || methodName.contains("getResources")
                        || methodName.contains("getPackageManager")
                        || methodName.contains("getClassLoader")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isGooglePlayServicesCrash(Throwable th) {
        if (th == null) {
            return false;
        }
        String message = th.getMessage();
        if (message != null) {
            return message.contains("Google Play Services") || message.contains("GooglePlayServicesUtil")
                    || message.contains("GoogleApiAvailability") || message.contains(GmsCore.GMS_PKG);
        }
        StackTraceElement[] stackTrace = th.getStackTrace();
        if (stackTrace != null) {
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();
                if (className.contains(GmsCore.GMS_PKG) || className.contains("GooglePlayServicesUtil")
                        || className.contains("GoogleApiAvailability")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isAttributionSourceCrash(Throwable th) {
        if (th == null) {
            return false;
        }
        String message = th.getMessage();
        if (message != null) {
            return message.contains("AttributionSource") || message.contains("attribution")
                    || message.contains("Calling uid") || message.contains("source uid")
                    || message.contains("UID mismatch");
        }
        StackTraceElement[] stackTrace = th.getStackTrace();
        if (stackTrace != null) {
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();
                String methodName = element.getMethodName();
                if (className.contains("AttributionSource") || className.contains("ContentProvider")
                        || methodName.contains("enforceCallingUid")
                        || methodName.contains("enforceCallingUidAndPid")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isSocialMediaAppCrash(Throwable th) {
        if (th == null) {
            return false;
        }
        String message = th.getMessage();
        if (message != null) {
            return message.contains("Facebook") || message.contains("Instagram")
                    || message.contains("WhatsApp") || message.contains("Telegram")
                    || message.contains("Twitter") || message.contains("TikTok")
                    || message.contains("Snapchat") || message.contains("YouTube")
                    || message.contains("LinkedIn");
        }
        StackTraceElement[] stackTrace = th.getStackTrace();
        if (stackTrace != null) {
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();
                if (className.contains("com.facebook") || className.contains("com.instagram")
                        || className.contains("com.whatsapp") || className.contains("org.telegram")
                        || className.contains("com.twitter")
                        || className.contains("com.zhiliaoapp.musically")
                        || className.contains("com.snapchat")
                        || className.contains("com.google.android.youtube")
                        || className.contains("com.linkedin")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isWebViewCrash(Throwable th) {
        if (th == null) {
            return false;
        }
        String message = th.getMessage();
        if (message != null) {
            return message.contains("WebView") || message.contains("webview")
                    || message.contains("WebViewDatabase") || message.contains("WebSettings")
                    || message.contains("data directory");
        }
        StackTraceElement[] stackTrace = th.getStackTrace();
        if (stackTrace != null) {
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();
                String methodName = element.getMethodName();
                if (className.contains("WebView") || className.contains("WebViewDatabase")
                        || className.contains("WebSettings")
                        || methodName.contains("webView") || methodName.contains("WebView")) {
                    return true;
                }
            }
        }
        return false;
    }
}
