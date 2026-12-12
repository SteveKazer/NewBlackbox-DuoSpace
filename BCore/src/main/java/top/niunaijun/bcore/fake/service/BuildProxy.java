package top.niunaijun.bcore.fake.service;

import black.android.os.Build;
import top.niunaijun.bcore.fake.frameworks.FakeDeviceManager;
import top.niunaijun.bcore.fake.hook.ClassInvocationStub;

public class BuildProxy extends ClassInvocationStub {

    @Override
    protected Object getWho() {
        return Build.REF;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        // No device profile means: do not touch anything, behave like a plain clone.
        if (!FakeDeviceManager.hasConfig()) {
            return;
        }
        set("ro.product.board", Build.BOARD);
        set("ro.product.brand", Build.BRAND);
        set("ro.product.device", Build.DEVICE);
        set("ro.build.display.id", Build.DISPLAY);
        set("ro.build.host", Build.HOST);
        set("ro.build.id", Build.ID);
        set("ro.product.manufacturer", Build.MANUFACTURER);
        set("ro.product.model", Build.MODEL);
        set("ro.product.name", Build.PRODUCT);
        set("ro.build.tags", Build.TAGS);
        set("ro.build.type", Build.TYPE);
        set("ro.build.user", Build.USER);
    }

    private static void set(String key, black.Reflector.FieldWrapper<String> target) {
        String value = FakeDeviceManager.get(key, "");
        if (value.isEmpty()) {
            return;
        }
        target.set(value);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
