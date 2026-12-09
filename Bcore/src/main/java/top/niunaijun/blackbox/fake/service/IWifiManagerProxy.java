package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.net.wifi.WifiInfo;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Locale;

import black.android.net.wifi.BRIWifiManagerStub;
import black.android.net.wifi.BRWifiInfo;
import black.android.net.wifi.BRWifiSsid;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.entity.location.BLocation;
import top.niunaijun.blackbox.fake.frameworks.BLocationManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.MethodParameterUtils;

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

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        MethodParameterUtils.replaceFirstAppPkg(args);
        return super.invoke(proxy, method, args);
    }

    /**
     * Blocks surrounding real Wi-Fi scan results when fake location is enabled so
     * Gaode / Tencent / Baidu SDKs cannot snap location back via real router BSSIDs.
     */
    @ProxyMethod("getScanResults")
    public static class GetScanResults extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return Collections.emptyList();
            }
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                return Collections.emptyList();
            }
        }
    }

    @ProxyMethod("startScan")
    public static class StartScan extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return true;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getConnectionInfo")
    public static class GetConnectionInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            WifiInfo wifiInfo = (WifiInfo) method.invoke(who, args);
            if (wifiInfo == null || !BLocationManager.isFakeLocationEnable()) {
                return wifiInfo;
            }
            try {
                BLocation loc = BLocationManager.get().getLocation(
                        BActivityThread.getUserId(),
                        BActivityThread.getAppPackageName()
                );
                String seed = loc != null
                        ? String.format(Locale.US, "%.4f_%.4f", loc.getLatitude(), loc.getLongitude())
                        : BActivityThread.getAppPackageName();
                String bssid = generatePlausibleBssid(seed);
                String mac = generatePlausibleBssid("mac_" + BActivityThread.getUserId() + "_" + BActivityThread.getAppPackageName());
                String ssid = "TP-LINK_" + Integer.toHexString(Math.abs(seed.hashCode())).toUpperCase(Locale.US);
                if (ssid.length() > 12) {
                    ssid = ssid.substring(0, 12);
                }

                BRWifiInfo.get(wifiInfo)._set_mBSSID(bssid);
                BRWifiInfo.get(wifiInfo)._set_mMacAddress(mac);
                BRWifiInfo.get(wifiInfo)._set_mWifiSsid(BRWifiSsid.get().createFromAsciiEncoded(ssid));
            } catch (Throwable ignored) {
            }
            return wifiInfo;
        }
    }

    private static String generatePlausibleBssid(String seed) {
        int h = seed == null ? 0x31a5c7 : seed.hashCode();
        // Locally-valid unicast residential router prefix (avoiding BlackBox/emulator hardcoded MACs)
        int b1 = 0xD8;
        int b2 = 0x0D;
        int b3 = 0x17;
        int b4 = (h >>> 16) & 0xFF;
        int b5 = (h >>> 8) & 0xFF;
        int b6 = h & 0xFF;
        return String.format(Locale.US, "%02x:%02x:%02x:%02x:%02x:%02x", b1, b2, b3, b4, b5, b6);
    }
}
