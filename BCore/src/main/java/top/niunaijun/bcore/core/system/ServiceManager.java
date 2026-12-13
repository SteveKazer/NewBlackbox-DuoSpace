package top.niunaijun.bcore.core.system;

import android.os.IBinder;

import java.util.HashMap;
import java.util.Map;

import top.niunaijun.bcore.BlackBoxCore;
import top.niunaijun.bcore.core.system.accounts.BAccountManagerService;
import top.niunaijun.bcore.core.system.am.BActivityManagerService;
import top.niunaijun.bcore.core.system.am.BJobManagerService;
import top.niunaijun.bcore.core.system.location.BLocationManagerService;
import top.niunaijun.bcore.core.system.notification.BNotificationManagerService;
import top.niunaijun.bcore.core.system.os.BStorageManagerService;
import top.niunaijun.bcore.core.system.pm.BPackageManagerService;
import top.niunaijun.bcore.core.system.pm.BXposedManagerService;
import top.niunaijun.bcore.core.system.user.BUserManagerService;

public class ServiceManager {
    public static final String ACTIVITY_MANAGER = "activity_manager";
    public static final String JOB_MANAGER = "job_manager";
    public static final String PACKAGE_MANAGER = "package_manager";
    public static final String STORAGE_MANAGER = "storage_manager";
    public static final String USER_MANAGER = "user_manager";
    public static final String XPOSED_MANAGER = "xposed_manager";
    public static final String ACCOUNT_MANAGER = "account_manager";
    public static final String LOCATION_MANAGER = "location_manager";
    public static final String NOTIFICATION_MANAGER = "notification_manager";

    private final Map<String, IBinder> mCaches = new HashMap<>();

    private static final class SServiceManagerHolder {
        static final ServiceManager sServiceManager = new ServiceManager();
    }

    public static ServiceManager get() {
        return SServiceManagerHolder.sServiceManager;
    }

    public static IBinder getService(String name) {
        return get().getServiceInternal(name);
    }

    private ServiceManager() {
        mCaches.put(ACTIVITY_MANAGER, BActivityManagerService.get());
        mCaches.put(JOB_MANAGER, BJobManagerService.get());
        mCaches.put(PACKAGE_MANAGER, BPackageManagerService.get());
        mCaches.put(STORAGE_MANAGER, BStorageManagerService.get());
        mCaches.put(USER_MANAGER, BUserManagerService.get());
        mCaches.put(XPOSED_MANAGER, BXposedManagerService.get());
        mCaches.put(ACCOUNT_MANAGER, BAccountManagerService.get());
        mCaches.put(LOCATION_MANAGER, BLocationManagerService.get());
        mCaches.put(NOTIFICATION_MANAGER, BNotificationManagerService.get());
    }

    public IBinder getServiceInternal(String name) {
        return mCaches.get(name);
    }

    public static void initBlackManager() {
        initService(ACTIVITY_MANAGER);
        initService(JOB_MANAGER);
        initService(PACKAGE_MANAGER);
        initService(STORAGE_MANAGER);
        initService(USER_MANAGER);
        initService(XPOSED_MANAGER);
        initService(ACCOUNT_MANAGER);
        initService(LOCATION_MANAGER);
        initService(NOTIFICATION_MANAGER);
    }

    private static void initService(String name) {
        try {
            IBinder binder = BlackBoxCore.get().getService(name);
            if (binder == null) {
                top.niunaijun.bcore.utils.Slog.d("ServiceManager", "service unavailable: " + name);
                BlackBoxCore.get().recordEngineError("service unavailable: " + name);
            }
        } catch (Throwable t) {
            top.niunaijun.bcore.utils.Slog.d("ServiceManager", "service init error: " + name + " " + t);
            BlackBoxCore.get().recordEngineError("service init error: " + name + " " + t);
        }
    }
}
