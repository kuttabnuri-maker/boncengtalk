package com.example

import com.example.cockpit.RouteCardMath
import com.example.cockpit.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CockpitLogicUnitTest {

    @Test
    fun normalizeRoutePoints_handlesEmptyAndSinglePointSafely() {
        val empty = RouteCardMath.normalizeRoutePoints(emptyList(), 0f, 0f, 1000f, 1000f)
        assertTrue(empty.isEmpty())

        val single = RouteCardMath.normalizeRoutePoints(
            points = listOf(TrackPoint(-6.2088, 106.8456)),
            targetLeft = 100f,
            targetTop = 200f,
            targetWidth = 800f,
            targetHeight = 600f
        )
        assertEquals(1, single.size)
        assertEquals(500f, single[0].x, 0.01f)
        assertEquals(500f, single[0].y, 0.01f)
        assertFalse(single[0].x.isNaN() || single[0].y.isNaN())
    }

    @Test
    fun normalizeRoutePoints_appliesCosLatitudeAspectRatioCorrection() {
        // At ~60° latitude, cos(60°) = 0.5, so equal lat & lng degree spans
        // should project to width ≈ 0.5 * height (not stretched into a square!).
        val points = listOf(
            TrackPoint(lat = 59.995, lng = 10.000),
            TrackPoint(lat = 60.005, lng = 10.010)
        )
        val normalized = RouteCardMath.normalizeRoutePoints(
            points = points,
            targetLeft = 0f,
            targetTop = 0f,
            targetWidth = 1000f,
            targetHeight = 1000f,
            paddingPx = 0f
        )

        val projectedWidth = abs(normalized[1].x - normalized[0].x)
        val projectedHeight = abs(normalized[1].y - normalized[0].y)
        val ratio = projectedWidth / projectedHeight

        assertEquals(0.5f, ratio, 0.02f)
        // Higher latitude must be placed closer to the top (smaller Y)
        assertTrue(normalized[1].y < normalized[0].y)
    }

    @Test
    fun normalizeRoutePoints_handlesIdenticalCoordinatesWithoutNaN() {
        val dupes = listOf(
            TrackPoint(-6.9175, 107.6191),
            TrackPoint(-6.9175, 107.6191)
        )
        val normalized = RouteCardMath.normalizeRoutePoints(dupes, 0f, 0f, 400f, 400f)
        assertEquals(2, normalized.size)
        normalized.forEach { pt ->
            assertFalse(pt.x.isNaN() || pt.y.isNaN())
            assertEquals(200f, pt.x, 0.01f)
            assertEquals(200f, pt.y, 0.01f)
        }
    }

    @Test
    fun computeElevationGain_ignoresNoiseBelow3Meters() {
        // Jitter +1.5m, -1.2m, +2.0m (< 3m) should add 0m
        val noisyFlat = listOf(100.0, 101.5, 100.3, 102.3, 100.8)
        assertEquals(0.0, RouteCardMath.computeElevationGainM(noisyFlat), 0.01)

        // Climbs: 100 -> 104 (+4m), 104 -> 101 (descent resets anchor to 101), 101 -> 107 (+6m) => total 10m
        val hilly = listOf(100.0, 102.0, 104.0, 101.0, 102.5, 107.0)
        assertEquals(10.0, RouteCardMath.computeElevationGainM(hilly), 0.01)
    }

    @Test
    fun compassLabel_andIndonesianFormatters_areAccurate() {
        assertEquals("U", RouteCardMath.compassLabel(350f))
        assertEquals("U", RouteCardMath.compassLabel(10f))
        assertEquals("T", RouteCardMath.compassLabel(90f))
        assertEquals("S", RouteCardMath.compassLabel(180f))
        assertEquals("B", RouteCardMath.compassLabel(270f))

        assertEquals("12,4 km", RouteCardMath.formatDistanceKmId(12.4))
        assertEquals("62 km/h", RouteCardMath.formatSpeedKmhId(61.8f))
        assertEquals("05:09", RouteCardMath.formatDurationId(309L))
        assertEquals("1:02:03", RouteCardMath.formatDurationId(3723L))
    }

    @Test
    fun downsamplePoints_preservesStartEndAndCapsSize() {
        val raw = List(2000) { i -> TrackPoint(-6.0 + i * 0.0001, 106.0 + i * 0.0001) }
        val result = RouteCardMath.downsamplePoints(raw, maxCount = 500)
        assertEquals(500, result.size)
        assertEquals(raw.first(), result.first())
        assertEquals(raw.last(), result.last())
    }
}
