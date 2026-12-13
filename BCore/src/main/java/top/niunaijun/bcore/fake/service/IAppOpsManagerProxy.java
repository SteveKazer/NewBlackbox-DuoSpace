package top.niunaijun.bcore.fake.service;

import android.app.AppOpsManager;
import android.content.Context;

import java.lang.reflect.Method;

import black.android.os.ServiceManager;
import black.com.android.internal.app.IAppOpsService;
import top.niunaijun.bcore.BlackBoxCore;
import top.niunaijun.bcore.fake.frameworks.BLocationManager;
import top.niunaijun.bcore.fake.hook.BinderInvocationStub;
import top.niunaijun.bcore.fake.hook.MethodHook;
import top.niunaijun.bcore.fake.hook.ProxyMethod;
import top.niunaijun.bcore.utils.MethodParameterUtils;

public class IAppOpsManagerProxy extends BinderInvocationStub {
    public IAppOpsManagerProxy() {
        super(ServiceManager.getService.call(Context.APP_OPS_SERVICE));
    }

    @Override
    protected Object getWho() {
        return IAppOpsService.Stub.asInterface.call(ServiceManager.getService.call(Context.APP_OPS_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        if (black.android.app.AppOpsManager.mService != null) {
            AppOpsManager appOpsManager = (AppOpsManager) BlackBoxCore.getContext().getSystemService(Context.APP_OPS_SERVICE);
            try {
                black.android.app.AppOpsManager.mService.set(appOpsManager, getProxyInvocation());
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        replaceSystemService(Context.APP_OPS_SERVICE);

    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        MethodParameterUtils.replaceFirstAppPkg(args);
        MethodParameterUtils.replaceLastUid(args);
        return super.invoke(proxy, method, args);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }


    @ProxyMethod("noteProxyOperation")
    public static class NoteProxyOperation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return AppOpsManager.MODE_ALLOWED;
        }
    }

    @ProxyMethod("checkPackage")
    public static class CheckPackage extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // TODO
            return AppOpsManager.MODE_ALLOWED;
        }
    }

    @ProxyMethod("checkOperation")
    public static class CheckOperation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceLastUid(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("noteOperation")
    public static class NoteOperation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    /**
     * 定位类 AppOps：checkOp / unsafeCheckOp / checkOpNoThrow / noteOp / startOp / finishOp。
     * 这些接口之前完全没有被拦截，分身应用（如百度地图 SDK）自查 AppOps 时会拿到
     * "无定位权限"的结论，从而根本不去请求定位。
     */
    public abstract static class LocationOpHook extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (isLocationOpArgs(args) && BLocationManager.isFakeLocationEnable()) {
                return modeResult(method);
            }
            MethodParameterUtils.replaceLastUid(args);
            return method.invoke(who, args);
        }

        private boolean isLocationOpArgs(Object[] args) {
            if (args == null || args.length == 0 || !(args[0] instanceof Integer)) {
                return false;
            }
            return BLocationManager.isLocationOp((Integer) args[0]);
        }

        /** void 方法返回 null，其它返回 MODE_ALLOWED。 */
        private Object modeResult(Method method) {
            if (method.getReturnType() == void.class) {
                return null;
            }
            return AppOpsManager.MODE_ALLOWED;
        }
    }

    @ProxyMethod("checkOp")
    public static class CheckOp extends LocationOpHook {
    }

    @ProxyMethod("unsafeCheckOp")
    public static class UnsafeCheckOp extends LocationOpHook {
    }

    @ProxyMethod("checkOpNoThrow")
    public static class CheckOpNoThrow extends LocationOpHook {
    }

    @ProxyMethod("noteOp")
    public static class NoteOp extends LocationOpHook {
    }

    @ProxyMethod("startOp")
    public static class StartOp extends LocationOpHook {
    }

    @ProxyMethod("finishOp")
    public static class FinishOp extends LocationOpHook {
    }
}
