package top.niunaijun.blackbox.core.system;

import android.os.Process;
import android.text.TextUtils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * M1: /proc 虚拟身份伪装。
 *
 * <p>原生 IO 重定向（IO.cpp 的 openat hook + libcore.io.Linux JniHook）已经支持
 * 把 /proc/self/xxx 的读取指向我们指定的文件。这里只负责生成"看起来像真机独立应用"的
 * 伪文件内容，然后交给 {@link IOCore#addRedirect(String, String)} 注册规则。
 *
 * <p>覆盖四项：
 * <ul>
 *   <li>cmdline — 目标应用包名（引擎原先已做，这里保证是纯包名）</li>
 *   <li>environ — 去掉宿主包名 / CLASSPATH / LD_* 里的宿主路径痕迹</li>
 *   <li>status  — Name/Uid/Gid/Groups 改成虚拟身份，TracerPid 固定为 0</li>
 *   <li>maps    — 去掉引擎 so 与 /blackbox/ 路径，宿主包名换成目标包名</li>
 * </ul>
 */
public final class ProcFileSpoof {

    private static final String TAG = "ProcFileSpoof";

    private ProcFileSpoof() {
    }

    /**
     * 在 enableRedirect() 中添加规则之前调用。
     * 注意：此时重定向规则尚未注册，读取真实 /proc/self/* 不会被自己拦截。
     */
    public static void install(File procDir, Map<String, String> rule) {
        try {
            String targetPkg = BActivityThread.getAppPackageName();
            if (TextUtils.isEmpty(targetPkg)) {
                targetPkg = BlackBoxCore.getHostPkg();
            }
            String hostPkg = BlackBoxCore.getHostPkg();
            int virtualUid = BActivityThread.getUid();
            if (virtualUid <= 0) {
                virtualUid = Process.myUid();
            }

            String selfProc = "/proc/self/";
            String proc = "/proc/" + Process.myPid() + "/";

            // cmdline: 引擎原逻辑写的是 record.processName，这里覆盖成纯目标包名
            File cmdline = new File(procDir, "cmdline");
            writeQuiet(cmdline, (targetPkg + "\0").getBytes(StandardCharsets.UTF_8));
            rule.put(selfProc + "cmdline", cmdline.getAbsolutePath());
            rule.put(proc + "cmdline", cmdline.getAbsolutePath());

            // environ: NUL 分隔，过滤宿主痕迹
            File environ = new File(procDir, "environ");
            byte[] rawEnviron = readQuiet(new File(selfProc + "environ"));
            if (rawEnviron != null) {
                writeQuiet(environ, rewriteEnviron(rawEnviron, hostPkg, targetPkg));
                rule.put(selfProc + "environ", environ.getAbsolutePath());
                rule.put(proc + "environ", environ.getAbsolutePath());
            }

            // status: 身份字段改写 + TracerPid 归零
            File status = new File(procDir, "status");
            byte[] rawStatus = readQuiet(new File(selfProc + "status"));
            if (rawStatus != null) {
                String rewritten = rewriteStatus(
                        new String(rawStatus, StandardCharsets.UTF_8),
                        targetPkg, virtualUid);
                writeQuiet(status, rewritten.getBytes(StandardCharsets.UTF_8));
                rule.put(selfProc + "status", status.getAbsolutePath());
                rule.put(proc + "status", status.getAbsolutePath());
            }

            // maps: 过滤引擎 so 与宿主路径
            File maps = new File(procDir, "maps");
            byte[] rawMaps = readQuiet(new File(selfProc + "maps"));
            if (rawMaps != null) {
                String rewritten = rewriteMaps(
                        new String(rawMaps, StandardCharsets.UTF_8), hostPkg, targetPkg);
                writeQuiet(maps, rewritten.getBytes(StandardCharsets.UTF_8));
                rule.put(selfProc + "maps", maps.getAbsolutePath());
                rule.put(proc + "maps", maps.getAbsolutePath());
            }

            Slog.d(TAG, "installed for " + targetPkg + " uid=" + virtualUid);
        } catch (Throwable t) {
            Slog.d(TAG, "install failed: " + t);
        }
    }

    /** 重写 environ：去掉宿主包名与动态库环境痕迹（NUL 分隔）。 */
    public static byte[] rewriteEnviron(byte[] raw, String hostPkg, String targetPkg) {
        String text = new String(raw, StandardCharsets.UTF_8);
        String[] entries = text.split("\0", -1);
        List<String> kept = new ArrayList<>();
        for (String entry : entries) {
            if (entry.isEmpty()) {
                continue;
            }
            if (entry.contains(hostPkg)) {
                // 关键：CLASSPATH / LD_LIBRARY_PATH 会直接暴露宿主包名
                entry = entry.replace(hostPkg, targetPkg);
            }
            kept.add(entry);
        }
        StringBuilder sb = new StringBuilder();
        for (String entry : kept) {
            sb.append(entry).append('\0');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** 重写 status：身份字段伪装 + TracerPid 归零。 */
    public static String rewriteStatus(String raw, String targetPkg, int virtualUid) {
        String name = targetPkg.length() > 15 ? targetPkg.substring(0, 15) : targetPkg;
        StringBuilder out = new StringBuilder();
        String[] lines = raw.split("\n", -1);
        for (String line : lines) {
            if (line.startsWith("Name:")) {
                out.append("Name:\t").append(name);
            } else if (line.startsWith("Uid:") || line.startsWith("Gid:")) {
                String prefix = line.substring(0, line.indexOf(':') + 1);
                out.append(prefix).append('\t')
                        .append(virtualUid).append('\t')
                        .append(virtualUid).append('\t')
                        .append(virtualUid).append('\t')
                        .append(virtualUid);
            } else if (line.startsWith("Groups:")) {
                out.append("Groups:\t").append(virtualUid);
            } else if (line.startsWith("TracerPid:")) {
                // 不调用真正的 ptrace(PTRACE_TRACEME)：那会占住 tracer 槽位，
                // 让 App 自己的 ptrace 自检失败，反而暴露。只把显示值归零。
                out.append("TracerPid:\t0");
            } else {
                out.append(line);
            }
            out.append('\n');
        }
        return out.toString();
    }

    /** 重写 maps：剔除引擎 so 与 /blackbox/ 路径，宿主包名换成目标包名。 */
    public static String rewriteMaps(String raw, String hostPkg, String targetPkg) {
        StringBuilder out = new StringBuilder();
        String[] lines = raw.split("\n", -1);
        for (String line : lines) {
            if (line.isEmpty()) {
                continue;
            }
            // 引擎/崩溃收集 native 库：整行剔除
            if (line.contains("libblackbox.so") || line.contains("libxcrash.so")) {
                continue;
            }
            // 宿主数据目录整体换成目标应用数据目录
            if (line.contains("/blackbox/")) {
                line = line.replace("/blackbox/", "/data/data/" + targetPkg + "/");
            }
            if (line.contains(hostPkg)) {
                line = line.replace(hostPkg, targetPkg);
            }
            out.append(line).append('\n');
        }
        return out.toString();
    }

    private static byte[] readQuiet(File file) {
        try {
            return FileUtils.toByteArray(java.nio.file.Files.newInputStream(file.toPath()));
        } catch (Throwable t) {
            Slog.d(TAG, "read " + file + " failed: " + t);
            return null;
        }
    }

    private static void writeQuiet(File file, byte[] data) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            FileUtils.writeToFile(data, file);
        } catch (IOException e) {
            Slog.d(TAG, "write " + file + " failed: " + e);
        }
    }
}
