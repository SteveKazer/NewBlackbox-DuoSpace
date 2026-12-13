package top.niunaijun.bcore.fake.frameworks;

import android.os.RemoteException;

import java.util.Collections;
import java.util.List;

import top.niunaijun.bcore.core.system.ServiceManager;
import top.niunaijun.bcore.core.system.pm.IBXposedManagerService;
import top.niunaijun.bcore.entity.pm.InstalledModule;

public class BXposedManager extends BlackManager<IBXposedManagerService> {
    private static final BXposedManager sXposedManager = new BXposedManager();

    public static BXposedManager get() {
        return sXposedManager;
    }

    @Override
    protected String getServiceName() {
        return ServiceManager.XPOSED_MANAGER;
    }

    /**
     * 服务 binder 未就绪（server 进程未启动/服务未发布）时 getService() 返回 null，
     * 真机上时序与模拟器不同会触发（DeepSeek 启动崩溃实锤）。
     * 未启用 Xposed / 无模块 是这里的正确降级语义：isXPEnable=false、模块列表为空。
     */
    public boolean isXPEnable() {
        IBXposedManagerService service = getService();
        if (service == null) return false;
        try {
            return service.isXPEnable();
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return false;
    }

    public void setXPEnable(boolean enable) {
        IBXposedManagerService service = getService();
        if (service == null) return;
        try {
            service.setXPEnable(enable);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public boolean isModuleEnable(String packageName) {
        IBXposedManagerService service = getService();
        if (service == null) return false;
        try {
            return service.isModuleEnable(packageName);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return false;
    }

    public void setModuleEnable(String packageName, boolean enable) {
        IBXposedManagerService service = getService();
        if (service == null) return;
        try {
            service.setModuleEnable(packageName, enable);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public List<InstalledModule> getInstalledModules() {
        IBXposedManagerService service = getService();
        if (service == null) return Collections.emptyList();
        try {
            return service.getInstalledModules();
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return Collections.emptyList();
    }
}
