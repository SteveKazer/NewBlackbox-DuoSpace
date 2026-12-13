package top.niunaijun.bcore.fake.service;

import android.content.Context;

import java.lang.reflect.Method;

import black.android.app.ILocaleManager;
import black.android.os.ServiceManager;
import top.niunaijun.bcore.fake.hook.BinderInvocationStub;
import top.niunaijun.bcore.fake.hook.MethodHook;
import top.niunaijun.bcore.fake.hook.ProxyMethod;

/**
 * Android 13+ 应用级语言设置（LocaleManager）代理。
 *
 * 目标应用（如 DeepSeek）会在自己的后台线程调用
 * LocaleManager.setApplicationLocales，该调用需要
 * android.permission.CHANGE_CONFIGURATION 权限，虚拟应用必然没有，
 * system server 会抛 SecurityException 导致应用崩溃。
 *
 * 处理：拦截 setApplicationLocales 静默返回（应用以为设置成功），
 * 其余方法全部透传真实服务。
 */
public class ILocaleManagerProxy extends BinderInvocationStub {
    public static final String TAG = "ILocaleManagerProxy";

    public ILocaleManagerProxy() {
        super(ServiceManager.getService.call(Context.LOCALE_SERVICE));
    }

    @Override
    protected Object getWho() {
        return ILocaleManager.Stub.asInterface.call(ServiceManager.getService.call(Context.LOCALE_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.LOCALE_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("setApplicationLocales")
    public static class SetApplicationLocales extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // 虚拟应用没有 CHANGE_CONFIGURATION 权限，真实调用必被 system server 拒绝。
            // 静默接受，不抛异常，让应用语言切换逻辑不崩。
            return null;
        }
    }
}
