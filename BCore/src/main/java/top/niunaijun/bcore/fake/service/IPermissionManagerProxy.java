package top.niunaijun.bcore.fake.service;

import android.content.pm.PackageManager;
import android.os.Build;

import java.lang.reflect.Method;

import black.android.app.ActivityThread;
import black.android.app.ApplicationPackageManager;
import black.android.app.ContextImpl;
import black.android.os.ServiceManager;
import black.android.permission.IPermissionManager;
import top.niunaijun.bcore.BlackBoxCore;
import top.niunaijun.bcore.fake.frameworks.BLocationManager;
import top.niunaijun.bcore.fake.hook.BinderInvocationStub;
import top.niunaijun.bcore.fake.hook.MethodHook;
import top.niunaijun.bcore.fake.hook.ProxyMethod;
import top.niunaijun.bcore.fake.service.base.PkgMethodProxy;
import top.niunaijun.bcore.fake.service.base.UidMethodProxy;
import top.niunaijun.bcore.utils.MethodParameterUtils;
import top.niunaijun.bcore.utils.Slog;
import top.niunaijun.bcore.utils.compat.BuildCompat;

public class IPermissionManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IPermissionManagerProxy";

    public IPermissionManagerProxy() {
        super(ServiceManager.getService.call("permissionmgr"));
    }

    @Override
    protected Object getWho() {
        return IPermissionManager.Stub.asInterface.call(ServiceManager.getService.call("permissionmgr"));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("permissionmgr");
        ActivityThread.sPermissionManager.set(proxyInvocation);

        Object systemContext = ActivityThread.getSystemContext.call(BlackBoxCore.mainThread());
        PackageManager packageManager = ContextImpl.mPackageManager.get(systemContext);
        if (packageManager != null) {
            try {
                ApplicationPackageManager.mPermissionManager.set(packageManager, proxyInvocation);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    @Override
    protected void onBindMethod() {
        super.onBindMethod();
        addMethodHook(new PkgMethodProxy("getPermissionInfo"));
        addMethodHook(new PkgMethodProxy("getPermissionFlags"));
        addMethodHook(new PkgMethodProxy("updatePermissionFlags"));
        addMethodHook(new PkgMethodProxy("grantRuntimePermission"));
        addMethodHook(new PkgMethodProxy("revokeRuntimePermission"));
        addMethodHook(new PkgMethodProxy("shouldShowRequestPermissionRationale"));
        addMethodHook(new PkgMethodProxy("isPermissionRevokedByPolicy"));
        addMethodHook(new PkgMethodProxy("startOneTimePermissionSession"));
        addMethodHook(new PkgMethodProxy("stopOneTimePermissionSession"));
        addMethodHook(new PkgMethodProxy("setAutoRevokeExempted"));
        addMethodHook(new PkgMethodProxy("isAutoRevokeExempted"));

        // 全版本挂载权限检查：Android 12+ 之前不挂的话，虚拟应用自查权限会落到宿主 uid 上，
        // 分身内应用（如百度地图/浏览器）判定"无定位权限"就根本不会去请求定位。
        addMethodHook(new CheckPermission());
        addMethodHook(new CheckUidPermission());

        if (BuildCompat.isT()) {
            addMethodHook(new PkgMethodProxy("getAllowlistedRestrictedPermissions"));
            addMethodHook(new PkgMethodProxy("addAllowlistedRestrictedPermission"));
            addMethodHook(new PkgMethodProxy("removeAllowlistedRestrictedPermission"));
        } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.S) {
            addMethodHook(new PkgMethodProxy("revokePostNotificationPermissionWithoutKillForTest"));
        } else {
            addMethodHook(new PkgMethodProxy("getWhitelistedRestrictedPermissions"));
            addMethodHook(new PkgMethodProxy("addWhitelistedRestrictedPermission"));
            addMethodHook(new PkgMethodProxy("removeWhitelistedRestrictedPermission"));
            addMethodHook(new PkgMethodProxy("setDefaultBrowser"));
            addMethodHook(new PkgMethodProxy("grantDefaultPermissionsToActiveLuiApp"));
            addMethodHook("checkDeviceIdentifierAccess", new MethodHook() {
                @Override
                protected Object hook(Object who, Method method, Object[] args) throws Throwable {
                    MethodParameterUtils.replaceFirstAppPkg(args);
                    MethodParameterUtils.replaceLastUid(args);
                    return method.invoke(who, args);
                }
            });
        }
    }

    /**
     * 虚拟定位开启时，定位权限直接判定为已授权。
     * 否则分身内的应用会因为宿主没拿到定位权限而放弃定位。
     */
    static Object grantLocationIfNeeded(Object[] args, Object result) {
        if (!(result instanceof Integer) || (Integer) result == PackageManager.PERMISSION_GRANTED) {
            return result;
        }
        if (args == null) {
            return result;
        }
        String permission = null;
        for (Object arg : args) {
            if (arg instanceof String && BLocationManager.isLocationPermission((String) arg)) {
                permission = (String) arg;
                break;
            }
        }
        if (permission == null) {
            return result;
        }
        if (BLocationManager.isFakeLocationEnable()) {
            Slog.d(TAG, "grant location permission for virtual app: " + permission);
            return PackageManager.PERMISSION_GRANTED;
        }
        return result;
    }

    @ProxyMethod("checkPermission")
    public static class CheckPermission extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            Object result = method.invoke(who, args);
            return grantLocationIfNeeded(args, result);
        }
    }

    @ProxyMethod("checkUidPermission")
    public static class CheckUidPermission extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceLastUid(args);
            Object result = method.invoke(who, args);
            return grantLocationIfNeeded(args, result);
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
