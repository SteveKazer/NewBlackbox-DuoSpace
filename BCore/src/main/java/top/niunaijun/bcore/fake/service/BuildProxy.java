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
        Build.BOARD.set(FakeDeviceManager.get("ro.product.board", ""));
        Build.BRAND.set(FakeDeviceManager.get("ro.product.brand", "Android"));
        Build.DEVICE.set(FakeDeviceManager.get("ro.product.device", ""));
        Build.DISPLAY.set(FakeDeviceManager.get("ro.build.display.id", ""));
        Build.HOST.set(FakeDeviceManager.get("ro.build.host", ""));
        Build.ID.set(FakeDeviceManager.get("ro.build.id", ""));
        Build.MANUFACTURER.set(FakeDeviceManager.get("ro.product.manufacturer", "Android"));
        Build.MODEL.set(FakeDeviceManager.get("ro.product.model", "Android"));
        Build.PRODUCT.set(FakeDeviceManager.get("ro.product.name", ""));
        Build.TAGS.set(FakeDeviceManager.get("ro.build.tags", "release-keys"));
        Build.TYPE.set(FakeDeviceManager.get("ro.build.type", "user"));
        Build.USER.set(FakeDeviceManager.get("ro.build.user", "builder"));
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
