package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.net.wifi.WifiInfo;
import android.util.Log;

import java.lang.reflect.Method;

import black.android.net.wifi.BRIWifiManagerStub;
import black.android.net.wifi.BRWifiInfo;
import black.android.net.wifi.BRWifiSsid;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;


public class IWifiManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IWifiManagerProxy";

    public IWifiManagerProxy() {
        super(BRServiceManager.get().getService(Context.WIFI_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIWifiManagerStub.get().asInterface(BRServiceManager.get().getService(Context.WIFI_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.WIFI_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("getConnectionInfo")
    public static class GetConnectionInfo extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            WifiInfo wifiInfo = (WifiInfo) method.invoke(who, args);
            String bssid = "ac:62:5a:82:65:c4";
            String ssid = "BlackBox_Wifi";
            // 虚拟定位开启且设置了目标城市 WiFi 时，用第一个热点替换硬编码值
            if (top.niunaijun.blackbox.fake.frameworks.BLocationManager.isFakeLocationEnable()) {
                java.util.List<top.niunaijun.blackbox.entity.location.BWiFi> list =
                        top.niunaijun.blackbox.fake.frameworks.BLocationManager.get().getWifiList(
                                top.niunaijun.blackbox.app.BActivityThread.getUserId(),
                                top.niunaijun.blackbox.app.BActivityThread.getAppPackageName());
                if (list != null && !list.isEmpty()) {
                    top.niunaijun.blackbox.entity.location.BWiFi first = list.get(0);
                    if (first.bssid != null && first.bssid.length() > 0) bssid = first.bssid;
                    if (first.ssid != null && first.ssid.length() > 0) ssid = first.ssid;
                }
            }
            BRWifiInfo.get(wifiInfo)._set_mBSSID(bssid);
            BRWifiInfo.get(wifiInfo)._set_mMacAddress(bssid);
            BRWifiInfo.get(wifiInfo)._set_mWifiSsid(BRWifiSsid.get().createFromAsciiEncoded(ssid));
            return wifiInfo;
        }

        public static String intIP2StringIP(int ip) {
            return (ip & 0xFF) + "." +
                    ((ip >> 8) & 0xFF) + "." +
                    ((ip >> 16) & 0xFF) + "." +
                    (ip >> 24 & 0xFF);
        }

        public static int ip2Int(String ipString) {
            
            String[] ipSlices = ipString.split("\\.");
            int rs = 0;
            for (int i = 0; i < ipSlices.length; i++) {
                
                int intSlice = Integer.parseInt(ipSlices[i]) << 8 * i;
                
                rs = rs | intSlice;
            }
            return rs;
        }
    }

    /**
     * 虚拟定位：伪造 WiFi 扫描结果（getScanResults）。
     * 高德/百度/银联等网络定位 SDK 会读周边 BSSID 发服务端算坐标，
     * 只改 LocationManager 无效，必须把扫描结果也换成目标城市的真实热点。
     * 未开启虚拟定位时原样放行，不影响正常使用。
     */
    @ProxyMethod("getScanResults")
    public static class GetScanResults extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (!top.niunaijun.blackbox.fake.frameworks.BLocationManager.isFakeLocationEnable()) {
                return method.invoke(who, args);
            }
            java.util.List<top.niunaijun.blackbox.entity.location.BWiFi> fake =
                    top.niunaijun.blackbox.fake.frameworks.BLocationManager.get().getWifiList(
                            top.niunaijun.blackbox.app.BActivityThread.getUserId(),
                            top.niunaijun.blackbox.app.BActivityThread.getAppPackageName());
            if (fake == null || fake.isEmpty()) {
                return method.invoke(who, args);
            }
            java.util.List<Object> result = new java.util.ArrayList<>();
            Class<?> scanResultClass = Class.forName("android.net.wifi.ScanResult");
            // ScanResult(String BSSID, String SSID, String capabilities, int level, int frequency)
            java.lang.reflect.Constructor<?> ctor = null;
            for (java.lang.reflect.Constructor<?> c : scanResultClass.getConstructors()) {
                Class<?>[] p = c.getParameterTypes();
                if (p.length >= 5 && p[0] == String.class && p[1] == String.class && p[3] == int.class) {
                    ctor = c;
                    break;
                }
            }
            if (ctor == null) return method.invoke(who, args);
            for (top.niunaijun.blackbox.entity.location.BWiFi w : fake) {
                try {
                    Object sr = ctor.newInstance(w.bssid, w.ssid,
                            w.capabilities > 0 ? "[WPA2-PSK-CCMP][ESS]" : "[ESS]",
                            w.level, w.frequency);
                    result.add(sr);
                } catch (Throwable ignored) {
                    // 单个构造失败不影响整体
                }
            }
            return result;
        }
    }
}
