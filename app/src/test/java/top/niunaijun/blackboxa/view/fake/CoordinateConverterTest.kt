package top.niunaijun.blackboxa.view.fake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinateConverterTest {

    @Test
    fun testWgs84Gcj02RoundTrip() {
        val wgsLat = 39.904690
        val wgsLng = 116.391275
        val gcj = CoordinateConverter.wgs84ToGcj02(wgsLat, wgsLng)
        val back = CoordinateConverter.gcj02ToWgs84(gcj.lat, gcj.lng)

        assertEquals(wgsLat, back.lat, 1e-6)
        assertEquals(wgsLng, back.lng, 1e-6)
    }

    @Test
    fun testWgs84Bd09RoundTrip() {
        val wgsLat = 31.241590
        val wgsLng = 121.495140
        val bd = CoordinateConverter.wgs84ToBd09(wgsLat, wgsLng)
        val back = CoordinateConverter.bd09ToWgs84(bd.lat, bd.lng)

        assertEquals(wgsLat, back.lat, 1e-5)
        assertEquals(wgsLng, back.lng, 1e-5)
    }

    @Test
    fun testMoveByAndDistance() {
        val startLat = 39.904690
        val startLng = 116.391275
        val moved = CoordinateConverter.moveBy(startLat, startLng, 100.0, 90f)
        val dist = CoordinateConverter.distanceMeters(startLat, startLng, moved.lat, moved.lng)
        val bearing = CoordinateConverter.bearingDegrees(startLat, startLng, moved.lat, moved.lng)

        assertTrue("Expected ~100m, got $dist", dist in 99.0..101.0)
        assertTrue("Expected ~90 deg, got $bearing", bearing in 89.0f..91.0f)
    }
}
