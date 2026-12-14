package top.niunaijun.bcore;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import black.android.app.ActivityThread;
import black.android.os.UserHandle;
import top.niunaijun.bcore.app.LauncherActivity;
import top.niunaijun.bcore.app.configuration.AppLifecycleCallback;
import top.niunaijun.bcore.app.configuration.ClientConfiguration;
import top.niunaijun.bcore.core.GmsCore;
import top.niunaijun.bcore.core.env.BEnvironment;
import top.niunaijun.bcore.core.system.DaemonService;
import top.niunaijun.bcore.core.system.ServiceManager;
import top.niunaijun.bcore.core.system.user.BUserHandle;
import top.niunaijun.bcore.core.system.user.BUserInfo;
import top.niunaijun.bcore.entity.pm.InstallOption;
import top.niunaijun.bcore.entity.pm.InstallResult;
import top.niunaijun.bcore.entity.pm.InstalledModule;
import top.niunaijun.bcore.fake.delegate.ContentProviderDelegate;
import top.niunaijun.bcore.fake.frameworks.BActivityManager;
import top.niunaijun.bcore.fake.frameworks.BJobManager;
import top.niunaijun.bcore.fake.frameworks.BPackageManager;
import top.niunaijun.bcore.fake.frameworks.BStorageManager;
import top.niunaijun.bcore.fake.frameworks.BUserManager;
import top.niunaijun.bcore.fake.frameworks.BXposedManager;
import top.niunaijun.bcore.fake.hook.HookManager;
import top.niunaijun.bcore.proxy.ProxyManifest;
import top.niunaijun.bcore.utils.FileUtils;
import top.niunaijun.bcore.utils.ShellUtils;
import top.niunaijun.bcore.utils.SimpleCrashFix;
import top.niunaijun.bcore.utils.Slog;
import top.niunaijun.bcore.utils.compat.BuildCompat;
import top.niunaijun.bcore.utils.compat.BundleCompat;
import top.niunaijun.bcore.utils.compat.XposedParserCompat;
import top.niunaijun.bcore.utils.provider.ProviderCall;

@SuppressLint({"StaticFieldLeak", "NewApi"})
public class BlackBoxCore extends ClientConfiguration {
    public static final String TAG = "BlackBoxCore";

    static {
        // 全局崩溃兜底（移植自 ALEX5402/NewBlackbox v4.0.0）：白名单吞掉
        // NullContext/GMS/WebView/AttributionSource/SocialMedia 崩溃 + 堆栈脱敏
        SimpleCrashFix.installSimpleFix();
    }

    /** server 探测最长耗时 */
    private static final long SERVER_PROBE_TIMEOUT = 4000L;
    /** server 不可达后的冷却期（期间快速失败，不再阻塞主线程） */
    private static final long SERVER_COOLDOWN = 3000L;
    /** vApp 进程探测超时：分身应用初始化失败就是闪退，必须耐心等 server 恢复 */
    private static final long VAPP_PROBE_TIMEOUT = 30000L;
    /** vApp 进程冷却期：短冷却，让下一个调用继续等待 server */
    private static final long VAPP_COOLDOWN = 500L;

    private static final BlackBoxCore sBlackBoxCore = new BlackBoxCore();
    private static Context sContext;
    private ProcessType mProcessType;
    private final Map<String, IBinder> mServices = new HashMap<>();
    /** server 进程(:black)可达性状态（进程内共享） */
    private volatile boolean mServerAlive = false;
    private volatile long mServerRetryAt = 0L;
    private final java.util.concurrent.atomic.AtomicBoolean mServerProbe =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private Thread.UncaughtExceptionHandler mExceptionHandler;
    private ClientConfiguration mClientConfiguration;
    private final List<AppLifecycleCallback> mAppLifecycleCallbacks = new ArrayList<>();
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final int mHostUid = Process.myUid();
    private final int mHostUserId = UserHandle.myUserId.call();

    public static BlackBoxCore get() {
        return sBlackBoxCore;
    }

    public Handler getHandler() {
        return mHandler;
    }

    public static PackageManager getPackageManager() {
        return sContext.getPackageManager();
    }

    public static String getHostPkg() {
        return get().getHostPackageName();
    }

    public static int getHostUid() {
        return get().mHostUid;
    }

    public static int getHostUserId() {
        return get().mHostUserId;
    }

    public static Context getContext() {
        return sContext;
    }

    public Thread.UncaughtExceptionHandler getExceptionHandler() {
        return mExceptionHandler;
    }

    public void setExceptionHandler(Thread.UncaughtExceptionHandler exceptionHandler) {
        mExceptionHandler = exceptionHandler;
    }

    public void doAttachBaseContext(Context context, ClientConfiguration clientConfiguration) {
        if (clientConfiguration == null) {
            throw new IllegalArgumentException("ClientConfiguration is null!");
        }

        if (BuildCompat.isPie()) {
            HiddenApiBypass.addHiddenApiExemptions("L");
        }

        sContext = context;
        mClientConfiguration = clientConfiguration;
        initNotificationManager();

        String processName = getProcessName(getContext());
        if (processName.equals(BlackBoxCore.getHostPkg())) {
            mProcessType = ProcessType.Main;
            startLogcat();
        } else if (processName.endsWith(getContext().getString(R.string.black_box_service_name))) {
            mProcessType = ProcessType.Server;
        } else {
            mProcessType = ProcessType.BAppClient;
        }

        if (BlackBoxCore.get().isBlackProcess()) {
            BEnvironment.load();
        }

        if (isServerProcess()) {
            if (clientConfiguration.isEnableDaemonService()) {
                // 必须兜住：启动前台服务失败不能连带杀死 :black 进程
                try {
                    Intent intent = new Intent();
                    intent.setClass(getContext(), DaemonService.class);
                    if (BuildCompat.isOreo()) {
                        getContext().startForegroundService(intent);
                    } else {
                        getContext().startService(intent);
                    }
                } catch (Throwable t) {
                    Slog.e(TAG, "start daemon service failed: " + t);
                    recordEngineError("start daemon service failed: " + t);
                }
            }
        }

        // Native hooks must never run in the host (main) process: doing so causes
        // signal-level crashes on modern Android without any catchable exception.
        // Only the dedicated server process and virtual-app client processes need them.
        if (!isMainProcess()) {
            xcrash.XCrash.init(context);
            HookManager.get().init();
        }
        recordEngineDebug("boot", "attachBaseContext process=" + processName + " type=" + mProcessType);
    }

    public void doCreate() {
        long start = android.os.SystemClock.uptimeMillis();
        if (isBlackProcess()) {
            ContentProviderDelegate.init();
        }
        if (!isServerProcess()) {
            ServiceManager.initBlackManager();
        }
        recordEngineDebug("boot", "doCreate type=" + mProcessType + " cost="
                + (android.os.SystemClock.uptimeMillis() - start) + "ms serverAlive=" + mServerAlive);
    }

    public static Object mainThread() {
        return ActivityThread.currentActivityThread.call();
    }

    public void startActivity(Intent intent, int userId) {
        if (mClientConfiguration.isEnableLauncherActivity()) {
            LauncherActivity.launch(intent, userId);
        } else {
            getBActivityManager().startActivity(intent, userId);
        }
    }

    public static BJobManager getBJobManager() {
        return BJobManager.get();
    }

    public static BPackageManager getBPackageManager() {
        return BPackageManager.get();
    }

    public static BActivityManager getBActivityManager() {
        return BActivityManager.get();
    }

    public static BStorageManager getBStorageManager() {
        return BStorageManager.get();
    }

    public boolean launchApk(String packageName, int userId) {
        Intent launchIntentForPackage = getBPackageManager().getLaunchIntentForPackage(packageName, userId);
        if (launchIntentForPackage == null) {
            return false;
        }

        startActivity(launchIntentForPackage, userId);
        return true;
    }

    public boolean isInstalled(String packageName, int userId) {
        return getBPackageManager().isInstalled(packageName, userId);
    }

    public void uninstallPackageAsUser(String packageName, int userId) {
        getBPackageManager().uninstallPackageAsUser(packageName, userId);
    }

    public void uninstallPackage(String packageName) {
        getBPackageManager().uninstallPackage(packageName);
    }

    public InstallResult installPackageAsUser(String packageName, int userId) {
        try {
            PackageInfo packageInfo = getPackageManager().getPackageInfo(packageName, 0);
            return getBPackageManager().installPackageAsUser(packageInfo.applicationInfo.sourceDir, InstallOption.installBySystem(), userId);
        } catch (PackageManager.NameNotFoundException e) {
            e.printStackTrace();
            return new InstallResult().installError(e.getMessage());
        }
    }

    public InstallResult installPackageAsUser(File apk, int userId) {
        return getBPackageManager().installPackageAsUser(apk.getAbsolutePath(), InstallOption.installByStorage(), userId);
    }

    public InstallResult installPackageAsUser(Uri apk, int userId) {
        return getBPackageManager().installPackageAsUser(apk.toString(), InstallOption.installByStorage().makeUriFile(), userId);
    }

    public InstallResult installXPModule(File apk) {
        return getBPackageManager().installPackageAsUser(apk.getAbsolutePath(), InstallOption.installByStorage().makeXposed(), BUserHandle.USER_XPOSED);
    }

    public InstallResult installXPModule(Uri apk) {
        return getBPackageManager().installPackageAsUser(apk.toString(), InstallOption.installByStorage()
                .makeXposed()
                .makeUriFile(), BUserHandle.USER_XPOSED);
    }

    public InstallResult installXPModule(String packageName) {
        try {
            PackageInfo packageInfo = getPackageManager().getPackageInfo(packageName, 0);
            String path = packageInfo.applicationInfo.sourceDir;
            return getBPackageManager().installPackageAsUser(path, InstallOption.installBySystem().makeXposed(), BUserHandle.USER_XPOSED);
        } catch (PackageManager.NameNotFoundException e) {
            e.printStackTrace();
            return new InstallResult().installError(e.getMessage());
        }
    }

    public void uninstallXPModule(String packageName) {
        uninstallPackage(packageName);
    }

    public boolean isXPEnable() {
        return BXposedManager.get().isXPEnable();
    }

    public void setXPEnable(boolean enable) {
        BXposedManager.get().setXPEnable(enable);
    }

    public boolean isXposedModule(File file) {
        return XposedParserCompat.isXPModule(file.getAbsolutePath());
    }

    public boolean isInstalledXposedModule(String packageName) {
        return isInstalled(packageName, BUserHandle.USER_XPOSED);
    }

    public boolean isModuleEnable(String packageName) {
        return BXposedManager.get().isModuleEnable(packageName);
    }

    public void setModuleEnable(String packageName, boolean enable) {
        BXposedManager.get().setModuleEnable(packageName, enable);
    }

    public List<InstalledModule> getInstalledXPModules() {
        return BXposedManager.get().getInstalledModules();
    }

    public List<ApplicationInfo> getInstalledApplications(int flags, int userId) {
        return getBPackageManager().getInstalledApplications(flags, userId);
    }

    public List<PackageInfo> getInstalledPackages(int flags, int userId) {
        return getBPackageManager().getInstalledPackages(flags, userId);
    }

    public void clearPackage(String packageName, int userId) {
        BPackageManager.get().clearPackage(packageName, userId);
    }

    public void stopPackage(String packageName, int userId) {
        BPackageManager.get().stopPackage(packageName, userId);
    }

    public List<BUserInfo> getUsers() {
        return BUserManager.get().getUsers();
    }

    public BUserInfo createUser(int userId) {
        return BUserManager.get().createUser(userId);
    }

    public void deleteUser(int userId) {
        BUserManager.get().deleteUser(userId);
    }

    public List<AppLifecycleCallback> getAppLifecycleCallbacks() {
        return mAppLifecycleCallbacks;
    }

    public void removeAppLifecycleCallback(AppLifecycleCallback appLifecycleCallback) {
        mAppLifecycleCallbacks.remove(appLifecycleCallback);
    }

    public void addAppLifecycleCallback(AppLifecycleCallback appLifecycleCallback) {
        mAppLifecycleCallbacks.add(appLifecycleCallback);
    }

    public boolean isSupportGms() {
        return GmsCore.isSupportGms();
    }

    public boolean isInstallGms(int userId) {
        return GmsCore.isInstalledGoogleService(userId);
    }

    public InstallResult installGms(int userId) {
        return GmsCore.installGApps(userId);
    }

    public boolean uninstallGms(int userId) {
        GmsCore.uninstallGApps(userId);
        return !GmsCore.isInstalledGoogleService(userId);
    }

    public IBinder getService(String name) {
        IBinder binder = mServices.get(name);
        if (binder != null && binder.isBinderAlive()) {
            return binder;
        }

        // server 进程(:black)不可达时快速失败：探测是进程级共享的，
        // 否则每个调用点各自阻塞重试会把主线程拖死（表现为启动卡住黑屏）
        if (!ensureServerAlive()) {
            return null;
        }

        Bundle bundle = new Bundle();
        bundle.putString("_B_|_server_name_", name);
        // 单次调用失败常是瞬时的（:black 进程刚好重启/被回收），这里重试几次，
        // 避免一次偶发失败就把整个进程的服务通路打断
        for (int attempt = 1; attempt <= 3; attempt++) {
            Bundle vm = ProviderCall.callSafely(ProxyManifest.getBindProvider(), "VM", null, bundle, 2);
            if (vm != null) {
                IBinder newBinder = BundleCompat.getBinder(vm, "_B_|_server_");
                if (newBinder != null) {
                    mServices.put(name, newBinder);
                    return newBinder;
                }
                Slog.d(TAG, "getService: binder null for " + name);
                recordEngineError("getService(" + name + "): binder null in reply");
                return null;
            }
            if (attempt < 3) {
                android.os.SystemClock.sleep(200);
            }
        }
        Slog.d(TAG, "getService: provider reply null for " + name);
        recordEngineError("getService(" + name + "): provider reply null (3 attempts)");
        // 单次失败不进入长冷却，只标记 server 状态异常，下次调用会重新探测
        mServerAlive = false;
        mServerRetryAt = android.os.SystemClock.uptimeMillis() + 500;
        return null;
    }

    /**
     * server 进程(:black)可达性探测。
     * 整个进程共享一次探测，避免每个服务调用都各自阻塞等待。
     */
    public boolean ensureServerAlive() {
        if (mServerAlive) {
            return true;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (now < mServerRetryAt) {
            // 冷却期：已知 server 不可达，快速失败
            return false;
        }
        if (!mServerProbe.compareAndSet(false, true)) {
            // 其它线程正在探测，最多等 4 秒
            for (int i = 0; i < 40; i++) {
                android.os.SystemClock.sleep(100);
                if (mServerAlive) {
                    return true;
                }
            }
            return false;
        }
        // 宿主 Main 进程快速失败防黑屏；vApp 进程（BAppClient）必须耐心等待——
        // 分身应用初始化（makeApplication/Activity 启动）期间 server 被其他
        // 应用占用时，快速失败 = 初始化中断 = 闪退（TIM 黑屏、钉钉/云闪付/
        // edge 闪退的根因）。分身进程宁可多等，也要等到 server 恢复。
        boolean vapp = mProcessType == ProcessType.BAppClient;
        long probeTimeout = vapp ? VAPP_PROBE_TIMEOUT : SERVER_PROBE_TIMEOUT;
        long cooldown = vapp ? VAPP_COOLDOWN : SERVER_COOLDOWN;
        try {
            long deadline = android.os.SystemClock.uptimeMillis() + probeTimeout;
            while (android.os.SystemClock.uptimeMillis() < deadline) {
                IBinder probe = probeServer();
                if (probe != null) {
                    mServerAlive = true;
                    recordEngineDebug("server", "server alive");
                    return true;
                }
                android.os.SystemClock.sleep(250);
            }
            mServerAlive = false;
            mServerRetryAt = android.os.SystemClock.uptimeMillis() + cooldown;
            recordEngineError("server(:black) unreachable, cooldown " + cooldown + "ms");
            return false;
        } finally {
            mServerProbe.set(false);
        }
    }

    private IBinder probeServer() {
        try {
            Bundle bundle = new Bundle();
            bundle.putString("_B_|_server_name_", ServiceManager.ACTIVITY_MANAGER);
            Bundle vm = ProviderCall.callSafely(ProxyManifest.getBindProvider(), "VM", null, bundle, 1);
            if (vm == null) {
                return null;
            }
            return BundleCompat.getBinder(vm, "_B_|_server_");
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 引擎侧故障诊断：写入宿主 App 数据目录，宿主可在设置页展示。
     * 分身进程与 server 进程共享同一份文件。
     */
    public void recordEngineError(String message) {
        try {
            File dir = BEnvironment.getSystemDir();
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            File file = new File(dir, "engine-error.log");
            String line = System.currentTimeMillis() + " [" + getProcessNameSafe() + "] " + message + "\n";
            java.io.FileOutputStream fos = new java.io.FileOutputStream(file, true);
            try {
                fos.write(line.getBytes("UTF-8"));
            } finally {
                fos.close();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 引擎调试日志：定位链路等高频事件用它做可观测性，
     * 与 engine-error.log 分开，避免高频日志淹没关键错误。
     */
    public void recordEngineDebug(String tag, String message) {
        try {
            File dir = BEnvironment.getSystemDir();
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            File file = new File(dir, "engine-debug.log");
            if (file.exists() && file.length() > 256 * 1024) {
                // 体积控制：超过 256KB 重写
                file.delete();
            }
            String line = System.currentTimeMillis() + " [" + getProcessNameSafe() + "/" + tag + "] " + message + "\n";
            java.io.FileOutputStream fos = new java.io.FileOutputStream(file, true);
            try {
                fos.write(line.getBytes("UTF-8"));
            } finally {
                fos.close();
            }
        } catch (Throwable ignored) {
        }
    }

    private static String getProcessNameSafe() {
        try {
            // getRunningAppProcesses 在 Android 11+ 会被过滤，拿不到自己 :p0 进程，
            // 这里用 /proc/self/cmdline 更可靠
            byte[] cmdline = new byte[256];
            java.io.FileInputStream fis = new java.io.FileInputStream("/proc/self/cmdline");
            try {
                int n = fis.read(cmdline);
                if (n > 0) {
                    String name = new String(cmdline, 0, n, "UTF-8");
                    int end = name.indexOf('\0');
                    if (end > 0) {
                        name = name.substring(0, end);
                    }
                    if (!name.isEmpty()) {
                        return name;
                    }
                }
            } finally {
                fis.close();
            }
        } catch (Throwable ignored) {
        }
        try {
            return getProcessName(getContext());
        } catch (Throwable e) {
            return "unknown";
        }
    }

    /**
     * Process type
     */
    private enum ProcessType {
        /**
         * Server process
         */
        Server,
        /**
         * Black app process
         */
        BAppClient,
        /**
         * Main process
         */
        Main,
    }

    public boolean isBlackProcess() {
        return mProcessType == ProcessType.BAppClient;
    }

    public boolean isMainProcess() {
        return mProcessType == ProcessType.Main;
    }

    public boolean isServerProcess() {
        return mProcessType == ProcessType.Server;
    }

    @Override
    public boolean isHideRoot() {
        return mClientConfiguration.isHideRoot();
    }

    @Override
    public boolean isHideXposed() {
        return mClientConfiguration.isHideXposed();
    }

    @Override
    public String getHostPackageName() {
        return mClientConfiguration.getHostPackageName();
    }

    @Override
    public boolean requestInstallPackage(File file, int userId) {
        return mClientConfiguration.requestInstallPackage(file, userId);
    }

    private void startLogcat() {
        new Thread(() -> {
            File file = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), getContext().getPackageName() + "_logcat.txt");
            FileUtils.deleteDir(file);
            ShellUtils.execCommand("logcat -c", false);
            ShellUtils.execCommand("logcat -f " + file.getAbsolutePath(), false);
        }).start();
    }

    private static String getProcessName(Context context) {
        int pid = Process.myPid();
        String processName = null;
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        for (ActivityManager.RunningAppProcessInfo info : am.getRunningAppProcesses()) {
            if (info.pid == pid) {
                processName = info.processName;
                break;
            }
        }

        if (processName == null) {
            throw new RuntimeException("processName = null");
        }
        return processName;
    }

    public static boolean is64Bit() {
        if (BuildCompat.isM()) {
            return Process.is64Bit();
        } else {
            return Build.CPU_ABI.equals("arm64-v8a");
        }
    }

    private void initNotificationManager() {
        NotificationManager nm = (NotificationManager) BlackBoxCore.getContext().getSystemService(Context.NOTIFICATION_SERVICE);
        String CHANNEL_ONE_ID = BlackBoxCore.getContext().getPackageName() + ".blackbox_core";
        String CHANNEL_ONE_NAME = "blackbox_core";

        if (BuildCompat.isOreo()) {
            // 低优先级：保活通知不应该弹横幅打扰用户
            NotificationChannel notificationChannel = new NotificationChannel(CHANNEL_ONE_ID, CHANNEL_ONE_NAME, NotificationManager.IMPORTANCE_LOW);
            notificationChannel.setShowBadge(false);
            notificationChannel.setShowBadge(true);
            notificationChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(notificationChannel);
        }
    }
}
