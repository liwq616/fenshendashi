package top.niunaijun.blackboxa.view.fake

import android.content.Context
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.SystemClock
import android.util.Log

/**
 * Optional native Android MockLocation provider helper.
 * Requires the user to select this app as "Mock Location App" in Developer Options.
 * Useful as a lightweight fallback for low-risk apps or development testing outside the sandbox.
 */
object SystemMockLocationHelper {
    private const val TAG = "SystemMockLocation"
    private val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)

    fun pushLocation(
        context: Context,
        wgsLat: Double,
        wgsLng: Double,
        speed: Float = 0f,
        bearing: Float = 0f,
        accuracy: Float = 8f
    ): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        var anySuccess = false
        for (provider in providers) {
            try {
                ensureTestProvider(lm, provider)
                val loc = Location(provider).apply {
                    latitude = wgsLat
                    longitude = wgsLng
                    altitude = 42.0
                    this.accuracy = accuracy
                    this.speed = speed
                    this.bearing = bearing
                    time = System.currentTimeMillis()
                    elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        verticalAccuracyMeters = 4.0f
                        speedAccuracyMetersPerSecond = 0.5f
                        bearingAccuracyDegrees = 5.0f
                    }
                }
                lm.setTestProviderLocation(provider, loc)
                anySuccess = true
            } catch (se: SecurityException) {
                Log.w(TAG, "Mock location permission not granted in Developer Options: ${se.message}")
                return false
            } catch (t: Throwable) {
                Log.w(TAG, "pushLocation failed for $provider: ${t.message}")
            }
        }
        return anySuccess
    }

    fun stopMock(context: Context) {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        for (provider in providers) {
            try {
                lm.removeTestProvider(provider)
            } catch (_: Throwable) {
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun ensureTestProvider(lm: LocationManager, provider: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                lm.addTestProvider(
                    provider,
                    false,
                    false,
                    false,
                    false,
                    true,
                    true,
                    true,
                    ProviderProperties.POWER_USAGE_LOW,
                    ProviderProperties.ACCURACY_FINE
                )
            } else {
                lm.addTestProvider(
                    provider,
                    false,
                    false,
                    false,
                    false,
                    true,
                    true,
                    true,
                    Criteria.POWER_LOW,
                    Criteria.ACCURACY_FINE
                )
            }
        } catch (_: IllegalArgumentException) {
            // Provider already added.
        }
        try {
            lm.setTestProviderEnabled(provider, true)
        } catch (_: Throwable) {
        }
    }
}
