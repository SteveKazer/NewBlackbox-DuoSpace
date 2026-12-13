package top.niunaijun.bcore.fake.frameworks;

import android.os.IBinder;
import android.os.IInterface;

import java.lang.reflect.ParameterizedType;

import black.Reflector;
import top.niunaijun.bcore.BlackBoxCore;
import top.niunaijun.bcore.utils.Slog;

public abstract class BlackManager<Service extends IInterface> {
    public static final String TAG = "BlackManager";

    private Service mService;

    protected abstract String getServiceName();

    /**
     * 获取 server 进程(:black)提供的服务。
     *
     * <p>server 进程被系统回收后 provider 会短暂不可达。此时直接返回 null 会让调用点 NPE
     * （onActivityCreated / isXPEnable 等）；而每个调用点各自阻塞重试又会把主线程拖死
     * （表现为分身启动卡住黑屏）。因此重试与冷却统一收敛到
     * {@link BlackBoxCore#ensureServerAlive()}，进程内共享一次探测。
     */
    public Service getService() {
        if (mService != null && mService.asBinder().pingBinder() && mService.asBinder().isBinderAlive()) {
            return mService;
        }

        try {
            IBinder binder = BlackBoxCore.get().getService(getServiceName());
            if (binder == null) {
                return null;
            }
            Service service = Reflector.on(getTClass().getName() + "$Stub")
                    .staticMethod("asInterface", IBinder.class).callWithClass(binder);
            if (service == null) {
                return null;
            }
            mService = service;
            try {
                mService.asBinder().linkToDeath(new IBinder.DeathRecipient() {
                    @Override
                    public void binderDied() {
                        try {
                            mService.asBinder().unlinkToDeath(this, 0);
                        } catch (Throwable ignored) {
                        }
                        mService = null;
                    }
                }, 0);
            } catch (Throwable ignored) {
            }
            return mService;
        } catch (Throwable e) {
            Slog.d(TAG, "getService(" + getServiceName() + ") failed: " + e);
            return null;
        }
    }

    private Class<Service> getTClass() {
        return (Class<Service>) ((ParameterizedType) getClass().getGenericSuperclass()).getActualTypeArguments()[0];
    }
}
