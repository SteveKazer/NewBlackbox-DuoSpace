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
        if (!f.exists()) {
            return new JSONObject();
        }
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] data = new byte[(int) f.length()];
            int read = fis.read(data);
            if (read <= 0) {
                return new JSONObject();
            }
            return new JSONObject(new String(data, 0, read, "UTF-8"));
        } catch (Throwable e) {
            Slog.d(TAG, "read fail: " + e);
            return new JSONObject();
        }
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
        } catch (Throwable e) {
            Slog.d(TAG, "write fail: " + e);
        }
    }

    /** 保存某个包的虚拟定位。 */
    public static void put(int userId, String pkg, double lat, double lng) {
        if (pkg == null) {
            return;
        }
        synchronized (LOCK) {
            try {
                JSONObject root = read();
                JSONObject item = new JSONObject();
                item.put("lat", lat);
                item.put("lng", lng);
                root.put(key(userId, pkg), item);
                write(root);
            } catch (Throwable e) {
                Slog.d(TAG, "put fail: " + e);
            }
        }
    }

    /** 关闭某个包的虚拟定位。 */
    public static void remove(int userId, String pkg) {
        if (pkg == null) {
            return;
        }
        synchronized (LOCK) {
            try {
                JSONObject root = read();
                root.remove(key(userId, pkg));
                write(root);
            } catch (Throwable e) {
                Slog.d(TAG, "remove fail: " + e);
            }
        }
    }

    /** 读取某个包的虚拟定位，返回 {lat, lng}；不存在返回 null。 */
    public static double[] get(int userId, String pkg) {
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
                return new double[]{item.optDouble("lat", 0), item.optDouble("lng", 0)};
            } catch (Throwable e) {
                Slog.d(TAG, "get fail: " + e);
                return null;
            }
        }
    }
}
