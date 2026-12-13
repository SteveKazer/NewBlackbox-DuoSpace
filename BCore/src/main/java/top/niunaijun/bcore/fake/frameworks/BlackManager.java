package top.niunaijun.bcore.fake.frameworks;

import android.os.IBinder;
import android.os.IInterface;
import android.os.SystemClock;

import java.lang.reflect.ParameterizedType;

import black.Reflector;
import top.niunaijun.bcore.BlackBoxCore;
import top.niunaijun.bcore.utils.Slog;

public abstract class BlackManager<Service extends IInterface> {
    public static final String TAG = "BlackManager";

    /**
     * 服务 binder 获取超时。
     * server 进程(:black)被系统回收后重启需要时间，期间 client 进程取不到 binder，
     * 若直接返回 null 会在调用点触发 NPE（onActivityCreated / isXPEnable 等）。
     * 这里改为阻塞等待，最多 {@link #SERVICE_WAIT_TIMEOUT} 毫秒。
     */
    private static final long SERVICE_WAIT_TIMEOUT = 5000L;
    private static final long SERVICE_RETRY_INTERVAL = 150L;

    private Service mService;

    protected abstract String getServiceName();

    public Service getService() {
        if (mService != null && mService.asBinder().pingBinder() && mService.asBinder().isBinderAlive()) {
            return mService;
        }

        long deadline = SystemClock.uptimeMillis() + SERVICE_WAIT_TIMEOUT;
        int attempt = 0;
        do {
            attempt++;
            try {
                IBinder binder = BlackBoxCore.get().getService(getServiceName());
                if (binder != null) {
                    Service service = Reflector.on(getTClass().getName() + "$Stub")
                            .staticMethod("asInterface", IBinder.class).callWithClass(binder);
                    if (service != null) {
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
                        if (mService.asBinder().pingBinder()) {
                            return mService;
                        }
                        mService = null;
                    }
                }
            } catch (Throwable e) {
                Slog.d(TAG, "getService(" + getServiceName() + ") attempt " + attempt + " failed: " + e);
            }
            SystemClock.sleep(SERVICE_RETRY_INTERVAL);
        } while (SystemClock.uptimeMillis() < deadline);

        Slog.d(TAG, "getService(" + getServiceName() + ") timeout after " + attempt + " attempts");
        BlackBoxCore.get().recordEngineError("getService(" + getServiceName() + ") timeout, attempts=" + attempt);
        return null;
    }

    private Class<Service> getTClass() {
        return (Class<Service>) ((ParameterizedType) getClass().getGenericSuperclass()).getActualTypeArguments()[0];
    }
}
