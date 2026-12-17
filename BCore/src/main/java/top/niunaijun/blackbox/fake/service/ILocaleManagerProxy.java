package top.niunaijun.blackbox.fake.service;

import android.content.Context;

import java.lang.reflect.Method;

import black.android.app.BRILocaleManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;

/**
 * DeepSeek 等应用在分身内调用 LocaleManager.setApplicationLocales（Android 13+）
 * 会触发 SecurityException: Neither user 10291 nor current process has
 * android.permission.CHANGE_CONFIGURATION，线程直接死掉。
 * 分身进程没有该 signature 权限，也无法授予——这里把 setApplicationLocales
 * 改为静默 no-op（应用内语言设置不生效但不崩）。
 */
public class ILocaleManagerProxy extends BinderInvocationStub {
    public static final String TAG = "ILocaleManagerProxy";

    public ILocaleManagerProxy() {
        super(BRServiceManager.get().getService(Context.LOCALE_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRILocaleManagerStub.get().asInterface(BRServiceManager.get().getService(Context.LOCALE_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.LOCALE_SERVICE);
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        MethodParameterUtils.replaceAllAppPkg(args);
        return super.invoke(proxy, method, args);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("setApplicationLocales")
    public static class SetApplicationLocales extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return null;
        }
    }

    /**
     * ChatGPT 等也会调 getApplicationLocales（READ_APP_SPECIFIC_LOCALES 权限），同样 SecurityException。
     * 注意：绝不能返回 null——调用方会对返回值直接调 LocaleList.size()/isEmpty()，
     * 返回 null 会立刻触发 NPE（crash-20261217_113309/113314/113315/113317:
     * "Attempt to invoke virtual method 'int android.os.LocaleList.size()' on a null object reference"）。
     * 返回空 LocaleList 语义等价于"该应用未设置语言"，既不崩溃也不改变行为。
     */
    @ProxyMethod("getApplicationLocales")
    public static class GetApplicationLocales extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return android.os.LocaleList.getEmptyLocaleList();
        }
    }
}
