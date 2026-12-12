package top.niunaijun.bcore.fake.frameworks;

import java.io.File;
import java.io.FileInputStream;
import java.util.Properties;

import top.niunaijun.bcore.core.env.BEnvironment;

/**
 * Reads the real-device profile written by the host app before launching a virtual app.
 * The config file is a standard Java properties file at BEnvironment.getFakeDeviceConf().
 */
public final class FakeDeviceManager {
    private static final Properties sProps = new Properties();

    private FakeDeviceManager() {
    }

    public static synchronized void reload() {
        sProps.clear();
        File file = BEnvironment.getFakeDeviceConf();
        if (!file.exists()) return;
        try (FileInputStream in = new FileInputStream(file)) {
            sProps.load(in);
        } catch (Throwable ignored) {
        }
    }

    public static synchronized String get(String key, String def) {
        if (sProps.isEmpty()) {
            reload();
        }
        String value = sProps.getProperty(key);
        return value == null || value.isEmpty() ? def : value;
    }

    /**
     * True only when the host app actually wrote a real-device profile.
     * When false, the BuildProxy must leave the real device values untouched,
     * so a clone without device spoofing behaves exactly like a normal clone.
     */
    public static synchronized boolean hasConfig() {
        if (sProps.isEmpty()) {
            reload();
        }
        return !sProps.isEmpty();
    }
}
