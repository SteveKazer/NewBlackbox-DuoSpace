package top.niunaijun.bcore.fake.service;

import android.content.Context;

import java.lang.reflect.Method;

import black.android.net.IConnectivityManager;
import black.android.os.ServiceManager;
import top.niunaijun.bcore.BlackBoxCore;
import top.niunaijun.bcore.fake.hook.BinderInvocationStub;
import top.niunaijun.bcore.fake.hook.MethodHook;
import top.niunaijun.bcore.utils.MethodParameterUtils;

public class IConnectivityManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IConnectivityManagerProxy";

    public IConnectivityManagerProxy() {
        super(ServiceManager.getService.call(Context.CONNECTIVITY_SERVICE));
    }

    @Override
    protected Object getWho() {
        return IConnectivityManager.Stub.asInterface.call(ServiceManager.getService.call(Context.CONNECTIVITY_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.CONNECTIVITY_SERVICE);
    }

    @Override
    protected void onBindMethod() {
        super.onBindMethod();
        // 不能返回 null：等于告诉分身应用"当前一个网络都没有"，
        // 应用据此判定离线并报"网络错误"（DeepSeek 就是这样）。
        // 透传给系统，返回宿主设备真实的网络列表。
        addMethodHook(new LoggedForwardProxy("getAllNetworkInfo"));
        addMethodHook(new LoggedForwardProxy("getAllNetworks"));
        addMethodHook(new LoggedForwardProxy("getActiveNetworkInfo"));
        addMethodHook(new LoggedForwardProxy("getActiveNetwork"));
        addMethodHook(new LoggedForwardProxy("getNetworkCapabilities"));
        addMethodHook(new LoggedForwardProxy("getLinkProperties"));
        addMethodHook(new LoggedForwardProxy("isActiveNetworkMetered"));
    }

    /** 透传真实系统实现，并记录调用结果用于诊断 DeepSeek 一类应用的"网络错误"。 */
    public static class LoggedForwardProxy extends MethodHook {
        private final String mName;

        public LoggedForwardProxy(String name) {
            mName = name;
        }

        @Override
        protected String getMethodName() {
            return mName;
        }

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            Object result;
            try {
                result = method.invoke(who, args);
            } catch (Throwable t) {
                BlackBoxCore.get().recordEngineDebug(TAG, mName + " THREW " + t);
                throw t;
            }
            BlackBoxCore.get().recordEngineDebug(TAG, mName + " -> " + (result != null));
            return result;
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
