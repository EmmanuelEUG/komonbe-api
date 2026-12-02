package com.upchiapas.komonbe.domain.service

import com.upchiapas.komonbe.domain.model.GeoPoint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeoSpatialMathTest {

    @Test
    fun `should encode and decode polyline coordinates within street tolerance`() {
        val original = listOf(
            GeoPoint(16.7528, -93.1167),
            GeoPoint(16.7100, -93.1050),
            GeoPoint(16.6156, -93.0912),
        )

        val encoded = GeoSpatialMath.encodePolyline(original)
        val decoded = GeoSpatialMath.decodePolyline(encoded)

        assertEquals(original.size, decoded.size)
        original.zip(decoded).forEach { (expected, actual) ->
            assertEquals(expected.lat, actual.lat, 0.0001)
            assertEquals(expected.lng, actual.lng, 0.0001)
        }
    }

    @Test
    fun `should detect forward sub-segment direction and compute proportional sub-distance`() {
        val line = GeoSpatialMath.interpolateLine(
            origin = GeoPoint(16.7528, -93.1167),
            destination = GeoPoint(16.6156, -93.0912),
            segments = 10,
        )
        val boarding = GeoPoint(16.7300, -93.1120)
        val dropoff = GeoPoint(16.6500, -93.0980)

        val projA = GeoSpatialMath.projectPointOntoPolyline(line, boarding)
        val projB = GeoSpatialMath.projectPointOntoPolyline(line, dropoff)
        val subDist = GeoSpatialMath.subDistanceMeters(line, projA.fraction, projB.fraction)
        val totalDist = GeoSpatialMath.totalPolylineMeters(line)

        assertTrue(projA.fraction < projB.fraction)
        assertTrue(subDist > 5_000 && subDist < totalDist)
    }
}
