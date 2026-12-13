package top.niunaijun.bcore.core.system.location;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

import top.niunaijun.bcore.core.env.BEnvironment;
import top.niunaijun.bcore.utils.Slog;

/**
 * 虚拟定位本地存储。
 *
 * <p>server 进程(:black)与分身进程(:p0)属于同一个宿主 App，共享数据目录。
 * 这里用 JSON 明文保存每个包的虚拟定位：server 进程不可用（重启/被杀）时，
 * 分身进程仍能直接读到定位，不必依赖跨进程 IPC。
 */
public final class BLocationStore {

    private static final String TAG = "BLocationStore";
    private static final String FILE_NAME = "fake-location.json";
    private static final Object LOCK = new Object();

    /** 按文件修改时间缓存，避免每次定位查询都读盘。 */
    private static long sLastModified = -1L;
    private static JSONObject sCache = null;

    private BLocationStore() {
    }

    private static File file() {
        return new File(BEnvironment.getSystemDir(), FILE_NAME);
    }

    private static String key(int userId, String pkg) {
        return userId + "|" + pkg;
    }

    private static JSONObject read() {
        File f = file();
        long modified = f.lastModified();
        if (sCache != null && modified == sLastModified) {
            return sCache;
        }
        JSONObject root = new JSONObject();
        if (f.exists()) {
            try (FileInputStream fis = new FileInputStream(f)) {
                byte[] data = new byte[(int) f.length()];
                int read = fis.read(data);
                if (read > 0) {
                    root = new JSONObject(new String(data, 0, read, "UTF-8"));
                }
            } catch (Throwable e) {
                Slog.d(TAG, "read fail: " + e);
                root = new JSONObject();
            }
        }
        sCache = root;
        sLastModified = modified;
        return root;
    }

    private static void write(JSONObject root) {
        try {
            File dir = BEnvironment.getSystemDir();
            if (!dir.exists() && !dir.mkdirs()) {
                Slog.d(TAG, "mkdirs fail: " + dir);
                return;
            }
            File tmp = new File(dir, FILE_NAME + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(root.toString().getBytes("UTF-8"));
                fos.flush();
            }
            File target = file();
            if (target.exists() && !target.delete()) {
                Slog.d(TAG, "delete old fail");
            }
            if (!tmp.renameTo(target)) {
                Slog.d(TAG, "rename fail");
            }
            sCache = root;
            sLastModified = target.lastModified();
        } catch (Throwable e) {
            Slog.d(TAG, "write fail: " + e);
        }
    }

    /** 保存某个包的虚拟定位（同时表示已启用）。 */
    public static void put(int userId, String pkg, double lat, double lng) {
        if (pkg == null) {
            return;
        }
        synchronized (LOCK) {
            try {
                JSONObject root = read();
                JSONObject item = root.optJSONObject(key(userId, pkg));
                if (item == null) {
                    item = new JSONObject();
                    root.put(key(userId, pkg), item);
                }
                item.put("on", true);
                item.put("lat", lat);
                item.put("lng", lng);
                write(root);
            } catch (Throwable e) {
                Slog.d(TAG, "put fail: " + e);
            }
        }
    }

    /** 只切换开关状态，不改坐标。 */
    public static void setEnabled(int userId, String pkg, boolean enabled) {
        if (pkg == null) {
            return;
        }
        synchronized (LOCK) {
            try {
                JSONObject root = read();
                JSONObject item = root.optJSONObject(key(userId, pkg));
                if (item == null) {
                    item = new JSONObject();
                    root.put(key(userId, pkg), item);
                }
                item.put("on", enabled);
                write(root);
            } catch (Throwable e) {
                Slog.d(TAG, "setEnabled fail: " + e);
            }
        }
    }

    /** 关闭某个包的虚拟定位（保留坐标记录）。 */
    public static void remove(int userId, String pkg) {
        setEnabled(userId, pkg, false);
    }

    /**
     * 查询开关状态：null 表示本地没有记录（需回落到 server 查询），
     * true/false 表示本地已明确开启/关闭。
     */
    public static Boolean isEnabled(int userId, String pkg) {
        if (pkg == null) {
            return null;
        }
        synchronized (LOCK) {
            try {
                JSONObject root = read();
                JSONObject item = root.optJSONObject(key(userId, pkg));
                if (item == null) {
                    return null;
                }
                return item.optBoolean("on", false);
            } catch (Throwable e) {
                Slog.d(TAG, "isEnabled fail: " + e);
                return null;
            }
        }
    }

    /** 读取某个包的虚拟定位坐标，返回 {lat, lng}；不存在返回 null。 */
    public static double[] get(int userId, String pkg) {
        if (pkg == null) {
            return null;
        }
        synchronized (LOCK) {
            try {
                JSONObject root = read();
                JSONObject item = root.optJSONObject(key(userId, pkg));
                if (item == null || !item.has("lat") || !item.has("lng")) {
                    return null;
                }
                return new double[]{item.optDouble("lat", 0), item.optDouble("lng", 0)};
            } catch (Throwable e) {
                Slog.d(TAG, "get fail: " + e);
                return null;
            }
        }
    }

    /**
     * 忽略 userId 查找某个包的记录。
     * 写入方（宿主主进程）与读取方（分身进程）的 userId 理论上应一致，
     * 但虚拟环境里 userId 来源多样，这里兜底避免查不到定位。
     */
    public static Boolean isEnabledAnyUser(String pkg) {
        if (pkg == null) {
            return null;
        }
        synchronized (LOCK) {
            try {
                JSONObject root = read();
                Boolean found = null;
                java.util.Iterator<String> it = root.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (!k.endsWith("|" + pkg)) {
                        continue;
                    }
                    JSONObject item = root.optJSONObject(k);
                    if (item == null) {
                        continue;
                    }
                    Boolean on = item.optBoolean("on", false);
                    if (found == null || on) {
                        found = on;
                    }
                }
                return found;
            } catch (Throwable e) {
                Slog.d(TAG, "isEnabledAnyUser fail: " + e);
                return null;
            }
        }
    }

    /** 忽略 userId 读取某个包的坐标。 */
    public static double[] getAnyUser(String pkg) {
        if (pkg == null) {
            return null;
        }
        synchronized (LOCK) {
            try {
                JSONObject root = read();
                java.util.Iterator<String> it = root.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (!k.endsWith("|" + pkg)) {
                        continue;
                    }
                    JSONObject item = root.optJSONObject(k);
                    if (item == null || !item.has("lat") || !item.has("lng")) {
                        continue;
                    }
                    return new double[]{item.optDouble("lat", 0), item.optDouble("lng", 0)};
                }
                return null;
            } catch (Throwable e) {
                Slog.d(TAG, "getAnyUser fail: " + e);
                return null;
            }
        }
    }
}
