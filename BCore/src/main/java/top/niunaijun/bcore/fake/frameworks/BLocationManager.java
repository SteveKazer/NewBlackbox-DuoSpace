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
        if (pattern == CLOSE_MODE) {
            BLocationStore.remove(userId, pkg);
        }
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
        int pattern = CLOSE_MODE;
        try {
            IBLocationManagerService service = getService();
            if (service != null) {
                pattern = service.getPattern(userId, pkg);
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        if (pattern == CLOSE_MODE && pkg != null) {
            // server 未就绪/未同步时回落到本地存储
            if (BLocationStore.get(userId, pkg) != null) {
                pattern = OWN_MODE;
            }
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
        BLocation location = null;
        try {
            IBLocationManagerService service = getService();
            if (service != null) {
                location = service.getLocation(userId, pkg);
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        if (location == null && pkg != null) {
            // server 不可用时回落到本地存储，避免分身应用拿不到定位
            double[] ll = BLocationStore.get(userId, pkg);
            if (ll != null) {
                location = new BLocation(ll[0], ll[1]);
            }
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
