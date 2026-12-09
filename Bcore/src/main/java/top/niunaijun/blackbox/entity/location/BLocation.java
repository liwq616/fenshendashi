package top.niunaijun.blackbox.entity.location;

import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;

import java.lang.reflect.Method;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

public class BLocation implements Parcelable {

    private double mLatitude = 0.0;
    private double mLongitude = 0.0;
    private double mAltitude = 0.0;
    private float mSpeed = 0.0f;
    private float mBearing = 0.0f;
    private float mAccuracy = 0.0f;

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeDouble(this.mLatitude);
        dest.writeDouble(this.mLongitude);
        dest.writeDouble(this.mAltitude);
        dest.writeFloat(this.mSpeed);
        dest.writeFloat(this.mBearing);
        dest.writeFloat(this.mAccuracy);
    }

    public double getLatitude() {
        return mLatitude;
    }

    public void setLatitude(double latitude) {
        this.mLatitude = latitude;
    }

    public double getLongitude() {
        return mLongitude;
    }

    public void setLongitude(double longitude) {
        this.mLongitude = longitude;
    }

    public double getAltitude() {
        return mAltitude;
    }

    public void setAltitude(double altitude) {
        this.mAltitude = altitude;
    }

    public float getSpeed() {
        return mSpeed;
    }

    public void setSpeed(float speed) {
        this.mSpeed = speed;
    }

    public float getBearing() {
        return mBearing;
    }

    public void setBearing(float bearing) {
        this.mBearing = bearing;
    }

    public float getAccuracy() {
        return mAccuracy;
    }

    public void setAccuracy(float accuracy) {
        this.mAccuracy = accuracy;
    }

    public BLocation() {
    }

    public BLocation(double latitude, double longitude) {
        this.mLatitude = latitude;
        this.mLongitude = longitude;
    }

    public BLocation(double latitude, double longitude, double altitude, float speed, float bearing, float accuracy) {
        this.mLatitude = latitude;
        this.mLongitude = longitude;
        this.mAltitude = altitude;
        this.mSpeed = speed;
        this.mBearing = bearing;
        this.mAccuracy = accuracy;
    }

    public BLocation(Parcel in) {
        this.mLatitude = in.readDouble();
        this.mLongitude = in.readDouble();
        this.mAltitude = in.readDouble();
        this.mSpeed = in.readFloat();
        this.mBearing = in.readFloat();
        this.mAccuracy = in.readFloat();
    }

    public boolean isEmpty() {
        return mLatitude == 0.0 && mLongitude == 0.0;
    }

    public static final Parcelable.Creator<BLocation> CREATOR = new Parcelable.Creator<BLocation>() {
        @Override
        public BLocation createFromParcel(Parcel source) {
            return new BLocation(source);
        }

        @Override
        public BLocation[] newArray(int size) {
            return new BLocation[size];
        }
    };

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BLocation)) return false;
        BLocation that = (BLocation) o;
        return Double.compare(that.mLatitude, mLatitude) == 0
                && Double.compare(that.mLongitude, mLongitude) == 0
                && Double.compare(that.mAltitude, mAltitude) == 0
                && Float.compare(that.mSpeed, mSpeed) == 0
                && Float.compare(that.mBearing, mBearing) == 0
                && Float.compare(that.mAccuracy, mAccuracy) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mLatitude, mLongitude, mAltitude, mSpeed, mBearing, mAccuracy);
    }

    @Override
    public String toString() {
        return "BLocation{" +
                "latitude: " + mLatitude +
                ", longitude: " + mLongitude +
                ", altitude: " + mAltitude +
                ", speed: " + mSpeed +
                ", bearing: " + mBearing +
                ", accuracy: " + mAccuracy +
                '}';
    }

    public Location convert2SystemLocation() {
        return convert2SystemLocation(LocationManager.GPS_PROVIDER, true);
    }

    public Location convert2SystemLocation(String provider, boolean enableMicroDrift) {
        String resolvedProvider = (provider == null || provider.isEmpty())
                ? LocationManager.GPS_PROVIDER
                : provider;
        Location location = new Location(resolvedProvider);

        ThreadLocalRandom random = ThreadLocalRandom.current();
        double lat = mLatitude;
        double lng = mLongitude;

        // Add subtle realistic GPS jitter (~1.2m) when stationary so coordinates do not appear frozen.
        if (enableMicroDrift && mSpeed < 0.1f) {
            lat += (random.nextDouble() - 0.5) * 0.000024;
            lng += (random.nextDouble() - 0.5) * 0.000024;
        }

        double altitude = mAltitude != 0.0 ? mAltitude : (36.0 + random.nextDouble() * 14.0);
        float accuracy = mAccuracy > 0.0f ? mAccuracy : (5.0f + random.nextFloat() * 7.0f);

        location.setLatitude(lat);
        location.setLongitude(lng);
        location.setAltitude(altitude);
        location.setSpeed(Math.max(0.0f, mSpeed));
        location.setBearing(mBearing >= 0.0f ? (mBearing % 360.0f) : 0.0f);
        location.setAccuracy(accuracy);
        location.setTime(System.currentTimeMillis());
        location.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            location.setVerticalAccuracyMeters(3.0f + random.nextFloat() * 4.0f);
            location.setSpeedAccuracyMetersPerSecond(0.5f + random.nextFloat() * 0.8f);
            location.setBearingAccuracyDegrees(5.0f + random.nextFloat() * 8.0f);
        }

        // Explicitly clear mock provider flags so anti-cheat checks see a normal location.
        clearMockFlag(location);

        Bundle extraBundle = new Bundle();
        int satelliteCount = 8 + random.nextInt(7);
        extraBundle.putInt("satellites", satelliteCount);
        extraBundle.putInt("satellitesvalue", satelliteCount);
        location.setExtras(extraBundle);
        return location;
    }

    private static void clearMockFlag(Location location) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                location.setMock(false);
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Method setIsFromMockProvider = Location.class.getMethod("setIsFromMockProvider", boolean.class);
            setIsFromMockProvider.invoke(location, false);
        } catch (Throwable ignored) {
        }
    }
}
