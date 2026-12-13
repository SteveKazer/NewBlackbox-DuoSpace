package top.niunaijun.bcore.fake.frameworks;

import android.os.IBinder;
import android.os.RemoteException;

import java.util.ArrayList;
import java.util.List;

import top.niunaijun.bcore.app.BActivityThread;
import top.niunaijun.bcore.core.system.ServiceManager;
import top.niunaijun.bcore.core.system.location.BLocationStore;
import top.niunaijun.bcore.core.system.location.IBLocationManagerService;
import top.niunaijun.bcore.entity.location.BCell;
import top.niunaijun.bcore.entity.location.BLocation;

public class BLocationManager extends BlackManager<IBLocationManagerService> {
    private static final BLocationManager sLocationManager = new BLocationManager();

    public static final int CLOSE_MODE = 0;
    public static final int GLOBAL_MODE = 1;
    public static final int OWN_MODE = 2;

    /** AppOps: OP_COARSE_LOCATION */
    public static final int OP_COARSE_LOCATION = 0;
    /** AppOps: OP_FINE_LOCATION */
    public static final int OP_FINE_LOCATION = 1;

    /** 是否为定位相关权限。 */
    public static boolean isLocationPermission(String permission) {
        return "android.permission.ACCESS_FINE_LOCATION".equals(permission)
                || "android.permission.ACCESS_COARSE_LOCATION".equals(permission);
    }

    /** 是否为定位相关 AppOps。 */
    public static boolean isLocationOp(int op) {
        return op == OP_COARSE_LOCATION || op == OP_FINE_LOCATION;
    }

    public static BLocationManager get() {
        return sLocationManager;
    }

    @Override
    protected String getServiceName() {
        return ServiceManager.LOCATION_MANAGER;
    }

    public static boolean isFakeLocationEnable() {
        String pkg = BActivityThread.getAppPackageName();
        if (pkg == null) {
            return false;
        }
        return get().getPattern(BActivityThread.getUserId(), pkg) != CLOSE_MODE;
    }

    public static void disableFakeLocation(int userId, String pkg) {
        get().setPattern(userId, pkg, CLOSE_MODE);
    }

    public void setPattern(int userId, String pkg, int pattern) {
        // 先落本地状态：server 不可用时也要保证开关语义一致
        BLocationStore.setEnabled(userId, pkg, pattern != CLOSE_MODE);
        try {
            IBLocationManagerService service = getService();
            if (service != null) {
                service.setPattern(userId, pkg, pattern);
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public int getPattern(int userId, String pkg) {
        // 本地存储优先：定位查询是高频路径，走 IPC 在 server 不可用时会阻塞数秒
        Boolean local = BLocationStore.isEnabled(userId, pkg);
        if (local == null) {
            // 写入方与读取方的 userId 不一致时兜底
            local = BLocationStore.isEnabledAnyUser(pkg);
        }
        if (local != null) {
            return local ? OWN_MODE : CLOSE_MODE;
        }
        int pattern = CLOSE_MODE;
        try {
            IBLocationManagerService service = getService();
            if (service != null) {
                pattern = service.getPattern(userId, pkg);
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return pattern;
    }

    public List<BCell> getNeighboringCell(int userId, String pkg) {
        try {
            return getService().getNeighboringCell(userId, pkg);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return null;
    }

    public BCell getCell(int userId, String pkg) {
        try {
            return getService().getCell(userId, pkg);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return null;
    }

    public List<BCell> getAllCell(int userId, String pkg) {
        try {
            return getService().getAllCell(userId, pkg);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return new ArrayList<>();
    }

    public void setLocation(int userId, String pkg, BLocation location) {
        // 先写本地存储：无论 server 是否可用，分身进程都能直接读到定位
        if (location != null) {
            BLocationStore.put(userId, pkg, location.getLatitude(), location.getLongitude());
        }
        try {
            IBLocationManagerService service = getService();
            if (service != null) {
                service.setLocation(userId, pkg, location);
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public BLocation getLocation(int userId, String pkg) {
        // 本地存储优先（高频路径，避免每次都走跨进程 IPC）
        double[] ll = BLocationStore.get(userId, pkg);
        if (ll == null) {
            ll = BLocationStore.getAnyUser(pkg);
        }
        if (ll != null) {
            return new BLocation(ll[0], ll[1]);
        }
        BLocation location = null;
        try {
            IBLocationManagerService service = getService();
            if (service != null) {
                location = service.getLocation(userId, pkg);
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return location;
    }

    public void requestLocationUpdates(IBinder listener) {
        try {
            IBLocationManagerService service = getService();
            if (service != null) {
                service.requestLocationUpdates(listener, BActivityThread.getAppPackageName(), BActivityThread.getUserId());
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public void removeUpdates(IBinder listener) {
        try {
            IBLocationManagerService service = getService();
            if (service != null) {
                service.removeUpdates(listener);
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }
}
