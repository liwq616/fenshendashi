package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.IBinder;
import android.os.IInterface;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import black.android.os.BRServiceManager;
import black.com.android.internal.telephony.BRITelephonyStub;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.frameworks.BLocationManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Md5Utils;

public class ITelephonyManagerProxy extends BinderInvocationStub {
    public static final String TAG = "ITelephonyManagerProxy";

    public ITelephonyManagerProxy() {
        super(BRServiceManager.get().getService(Context.TELEPHONY_SERVICE));
    }

    @Override
    protected Object getWho() {
        IBinder telephony = BRServiceManager.get().getService(Context.TELEPHONY_SERVICE);
        return BRITelephonyStub.get().asInterface(telephony);
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.TELEPHONY_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    /**
     * Generates a deterministic 15-digit numeric identifier (valid IMEI/IMSI shape)
     * instead of exposing a raw 32-character hex MD5 string.
     */
    private static String generateNumericId(String prefix, String salt, int length) {
        String hash = Md5Utils.md5(BlackBoxCore.getHostPkg() + ":" + BActivityThread.getUserId() + ":" + salt);
        StringBuilder sb = new StringBuilder(prefix);
        for (int i = 0; i < hash.length() && sb.length() < length; i++) {
            char c = hash.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            } else {
                sb.append((c - 'a') % 10);
            }
        }
        while (sb.length() < length) {
            sb.append('0');
        }
        return sb.substring(0, length);
    }

    @ProxyMethod("getDeviceId")
    public static class GetDeviceId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return generateNumericId("86", "imei", 15);
        }
    }

    @ProxyMethod("getImeiForSlot")
    public static class getImeiForSlot extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return generateNumericId("86", "imei_slot", 15);
        }
    }

    @ProxyMethod("getMeidForSlot")
    public static class GetMeidForSlot extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return generateNumericId("A0", "meid_slot", 14);
        }
    }

    @ProxyMethod("isUserDataEnabled")
    public static class IsUserDataEnabled extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return true;
        }
    }

    @ProxyMethod("getLine1NumberForDisplay")
    public static class getLine1NumberForDisplay extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return null;
        }
    }

    @ProxyMethod("getSubscriberId")
    public static class GetSubscriberId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return generateNumericId("46000", "imsi", 15);
        }
    }

    @ProxyMethod("getDeviceIdWithFeature")
    public static class GetDeviceIdWithFeature extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return generateNumericId("86", "imei_feature", 15);
        }
    }

    /**
     * Prevents leaking real cell tower location when fake location is enabled.
     */
    @ProxyMethod("getCellLocation")
    public static class GetCellLocation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return null;
            }
            return method.invoke(who, args);
        }
    }

    /**
     * Returns empty List<CellInfo> when fake location is enabled (fixes ClassCastException
     * from returning List<BCell> and prevents real cell tower location leakage).
     */
    @ProxyMethod("getAllCellInfo")
    public static class GetAllCellInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return Collections.emptyList();
            }
            try {
                return method.invoke(who, args);
            } catch (Throwable e) {
                return Collections.emptyList();
            }
        }
    }

    /**
     * Android 10+ async cell info scan; prevents real cell tower leakage when spoofing.
     */
    @ProxyMethod("requestCellInfoUpdate")
    public static class RequestCellInfoUpdate extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                if (args != null) {
                    for (Object arg : args) {
                        if (arg instanceof IInterface && arg.getClass().getName().contains("CellInfoCallback")) {
                            final IInterface cb = (IInterface) arg;
                            BlackBoxCore.get().getHandler().post(() -> {
                                try {
                                    Method onCellInfo = cb.getClass().getMethod("onCellInfo", List.class);
                                    onCellInfo.invoke(cb, Collections.emptyList());
                                } catch (Throwable t) {
                                    Log.w(TAG, "requestCellInfoUpdate callback error: " + t.getMessage());
                                }
                            });
                            break;
                        }
                    }
                }
                return null;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getNetworkOperator")
    public static class GetNetworkOperator extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getNetworkTypeForSubscriber")
    public static class GetNetworkTypeForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable e) {
                return 0;
            }
        }
    }

    @ProxyMethod("getNeighboringCellInfo")
    public static class GetNeighboringCellInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return Collections.emptyList();
            }
            return method.invoke(who, args);
        }
    }
}
