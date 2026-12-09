package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.os.IInterface;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Objects;

import black.android.location.BRILocationManagerStub;
import black.android.location.provider.BRProviderProperties;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.entity.location.BLocation;
import top.niunaijun.blackbox.fake.frameworks.BLocationManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.MethodParameterUtils;

public class ILocationManagerProxy extends BinderInvocationStub {
    public static final String TAG = "ILocationManagerProxy";
    private static final String FUSED_PROVIDER = "fused";

    public ILocationManagerProxy() {
        super(BRServiceManager.get().getService(Context.LOCATION_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRILocationManagerStub.get().asInterface(BRServiceManager.get().getService(Context.LOCATION_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.LOCATION_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        MethodParameterUtils.replaceFirstAppPkg(args);

        String packageName = BActivityThread.getAppPackageName();
        if ("com.google.android.gms".equals(packageName) && !BLocationManager.isFakeLocationEnable()) {
            String name = method.getName();
            if ("getLastLocation".equals(name)
                    || "getLastKnownLocation".equals(name)
                    || "requestLocationUpdates".equals(name)) {
                Log.w(TAG, "Blocking location request from Google Play Services to prevent crash");
                return null;
            }
        }
        return super.invoke(proxy, method, args);
    }

    private static BLocation getActiveFakeLocation() {
        if (!BLocationManager.isFakeLocationEnable()) {
            return null;
        }
        BLocation loc = BLocationManager.get().getLocation(
                BActivityThread.getUserId(),
                BActivityThread.getAppPackageName()
        );
        if (loc == null || loc.isEmpty()) {
            return null;
        }
        return loc;
    }

    private static String extractProvider(Object[] args) {
        if (args == null) {
            return LocationManager.GPS_PROVIDER;
        }
        for (Object arg : args) {
            if (arg instanceof String) {
                String s = (String) arg;
                if (LocationManager.GPS_PROVIDER.equals(s)
                        || LocationManager.NETWORK_PROVIDER.equals(s)
                        || LocationManager.PASSIVE_PROVIDER.equals(s)
                        || FUSED_PROVIDER.equals(s)) {
                    return s;
                }
            }
        }
        return LocationManager.GPS_PROVIDER;
    }

    private static IInterface extractLocationListener(Object[] args) {
        if (args == null) {
            return null;
        }
        IInterface fallback = null;
        for (Object arg : args) {
            if (arg instanceof IInterface) {
                String name = arg.getClass().getName();
                if (name.contains("LocationListener")) {
                    return (IInterface) arg;
                }
                if (fallback == null) {
                    fallback = (IInterface) arg;
                }
            }
        }
        return fallback;
    }

    private static IInterface extractLocationCallback(Object[] args) {
        if (args == null) {
            return null;
        }
        for (Object arg : args) {
            if (arg instanceof IInterface) {
                String name = arg.getClass().getName();
                if (name.contains("LocationCallback") || name.contains("LocationListener")) {
                    return (IInterface) arg;
                }
            }
        }
        return null;
    }

    @ProxyMethod("registerGnssStatusCallback")
    public static class RegisterGnssStatusCallback extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return true;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getLastLocation")
    public static class GetLastLocation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            BLocation fake = getActiveFakeLocation();
            if (fake != null) {
                return fake.convert2SystemLocation(extractProvider(args), true);
            }
            try {
                return method.invoke(who, args);
            } catch (Exception e) {
                if (e.getCause() instanceof SecurityException) {
                    Log.w(TAG, "Location permission denied, returning null for getLastLocation");
                    return null;
                }
                throw e;
            }
        }
    }

    @ProxyMethod("getLastKnownLocation")
    public static class GetLastKnownLocation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            BLocation fake = getActiveFakeLocation();
            if (fake != null) {
                return fake.convert2SystemLocation(extractProvider(args), true);
            }
            try {
                return method.invoke(who, args);
            } catch (Exception e) {
                if (e.getCause() instanceof SecurityException) {
                    Log.w(TAG, "Location permission denied, returning null for getLastKnownLocation");
                    return null;
                }
                throw e;
            }
        }
    }

    /**
     * Android 11+ (API 30+) single-shot location API.
     */
    @ProxyMethod("getCurrentLocation")
    public static class GetCurrentLocation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            BLocation fake = getActiveFakeLocation();
            if (fake != null) {
                IInterface callback = extractLocationCallback(args);
                if (callback != null) {
                    final Location sysLocation = fake.convert2SystemLocation(extractProvider(args), true);
                    BlackBoxCore.get().getHandler().post(() -> {
                        try {
                            Method onLocation = callback.getClass().getMethod("onLocation", Location.class);
                            onLocation.invoke(callback, sysLocation);
                        } catch (Throwable t) {
                            Log.w(TAG, "getCurrentLocation callback failed: " + t.getMessage());
                        }
                    });
                    return null;
                }
            }
            try {
                return method.invoke(who, args);
            } catch (Exception e) {
                if (e.getCause() instanceof SecurityException) {
                    return null;
                }
                throw e;
            }
        }
    }

    /**
     * Android 12+ (API 31+) continuous location listener registration.
     */
    @ProxyMethod("registerLocationListener")
    public static class RegisterLocationListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                IInterface listener = extractLocationListener(args);
                if (listener != null) {
                    BLocationManager.get().requestLocationUpdates(listener.asBinder());
                    return null;
                }
            }
            try {
                return method.invoke(who, args);
            } catch (Exception e) {
                if (e.getCause() instanceof SecurityException) {
                    return null;
                }
                throw e;
            }
        }
    }

    /**
     * Android 12+ (API 31+) continuous location listener unregistration.
     */
    @ProxyMethod("unregisterLocationListener")
    public static class UnregisterLocationListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IInterface listener = extractLocationListener(args);
            if (listener != null) {
                BLocationManager.get().removeUpdates(listener.asBinder());
                if (BLocationManager.isFakeLocationEnable()) {
                    return null;
                }
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("requestLocationUpdates")
    public static class RequestLocationUpdates extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                IInterface listener = extractLocationListener(args);
                if (listener != null) {
                    BLocationManager.get().requestLocationUpdates(listener.asBinder());
                    return method.getReturnType() == void.class ? null : 0;
                }
            }
            try {
                return method.invoke(who, args);
            } catch (Exception e) {
                if (e.getCause() instanceof SecurityException) {
                    Log.w(TAG, "Location permission denied for requestLocationUpdates");
                    return method.getReturnType() == void.class ? null : 0;
                }
                throw e;
            }
        }
    }

    @ProxyMethod("removeUpdates")
    public static class RemoveUpdates extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IInterface listener = extractLocationListener(args);
            if (listener != null) {
                BLocationManager.get().removeUpdates(listener.asBinder());
                if (BLocationManager.isFakeLocationEnable()) {
                    return method.getReturnType() == void.class ? null : 0;
                }
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getProviderProperties")
    public static class GetProviderProperties extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object providerProperties = method.invoke(who, args);
            if (providerProperties != null && BLocationManager.isFakeLocationEnable()) {
                try {
                    BRProviderProperties.get(providerProperties)._set_mHasNetworkRequirement(false);
                    if (BLocationManager.get().getCell(BActivityThread.getUserId(), BActivityThread.getAppPackageName()) == null) {
                        BRProviderProperties.get(providerProperties)._set_mHasCellRequirement(false);
                    }
                } catch (Throwable ignored) {
                }
            }
            return providerProperties;
        }
    }

    @ProxyMethod("removeGpsStatusListener")
    public static class RemoveGpsStatusListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.getReturnType() == void.class ? null : 0;
        }
    }

    @ProxyMethod("getBestProvider")
    public static class GetBestProvider extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return LocationManager.GPS_PROVIDER;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getAllProviders")
    public static class GetAllProviders extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return Arrays.asList(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, FUSED_PROVIDER);
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("isProviderEnabledForUser")
    public static class IsProviderEnabledForUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable() && args != null && args.length > 0 && args[0] instanceof String) {
                String provider = (String) args[0];
                return Objects.equals(provider, LocationManager.GPS_PROVIDER)
                        || Objects.equals(provider, LocationManager.NETWORK_PROVIDER)
                        || Objects.equals(provider, FUSED_PROVIDER);
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("isProviderEnabled")
    public static class IsProviderEnabled extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable() && args != null && args.length > 0 && args[0] instanceof String) {
                String provider = (String) args[0];
                return Objects.equals(provider, LocationManager.GPS_PROVIDER)
                        || Objects.equals(provider, LocationManager.NETWORK_PROVIDER)
                        || Objects.equals(provider, FUSED_PROVIDER);
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("setExtraLocationControllerPackageEnabled")
    public static class SetExtraLocationControllerPackageEnabled extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.getReturnType() == void.class ? null : 0;
        }
    }
}
