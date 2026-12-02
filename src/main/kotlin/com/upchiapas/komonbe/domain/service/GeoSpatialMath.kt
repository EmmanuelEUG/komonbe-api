package com.upchiapas.komonbe.domain.service

import com.upchiapas.komonbe.domain.model.GeoPoint
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Projection metadata locating an arbitrary point along an ordered route polyline.
 */
data class PolylineProjection(
    val fraction: Double,
    val closestPoint: GeoPoint,
    val distanceMeters: Double,
)

/**
 * Pure Kotlin geospatial utilities supporting Google Encoded Polylines, WGS-84 Haversine distance,
 * and linear referencing used by both local spatial fallback and sub-segment math.
 */
object GeoSpatialMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /**
     * Computes great-circle distance in meters between two WGS-84 coordinates.
     */
    fun haversineMeters(a: GeoPoint, b: GeoPoint): Double {
        val dLat = (b.lat - a.lat) * PI / 180.0
        val dLng = (b.lng - a.lng) * PI / 180.0
        val lat1 = a.lat * PI / 180.0
        val lat2 = b.lat * PI / 180.0

        val sinLat = sin(dLat / 2.0)
        val sinLng = sin(dLng / 2.0)
        val h = sinLat * sinLat + cos(lat1) * cos(lat2) * sinLng * sinLng
        return 2.0 * EARTH_RADIUS_METERS * atan2(sqrt(h), sqrt(1.0 - h))
    }

    /**
     * Computes cumulative length of a polyline in meters.
     */
    fun totalPolylineMeters(points: List<GeoPoint>): Double {
        if (points.size < 2) return 0.0
        var sum = 0.0
        for (i in 0 until points.lastIndex) {
            sum += haversineMeters(points[i], points[i + 1])
        }
        return sum
    }

    /**
     * Projects a target point onto the closest segment of a polyline, returning normalized fraction [0, 1].
     */
    fun projectPointOntoPolyline(points: List<GeoPoint>, target: GeoPoint): PolylineProjection {
        require(points.isNotEmpty()) { "La polilínea no puede estar vacía" }
        if (points.size == 1) {
            return PolylineProjection(0.0, points.first(), haversineMeters(points.first(), target))
        }

        val totalLen = totalPolylineMeters(points)
        if (totalLen <= 0.0) {
            return PolylineProjection(0.0, points.first(), haversineMeters(points.first(), target))
        }

        var accumulatedLen = 0.0
        var bestDist = Double.MAX_VALUE
        var bestPoint = points.first()
        var bestDistAlong = 0.0

        for (i in 0 until points.lastIndex) {
            val p1 = points[i]
            val p2 = points[i + 1]
            val segLen = haversineMeters(p1, p2)

            // Local tangent-plane projection accounts for latitude longitude scaling
            val latScale = cos(((p1.lat + p2.lat) * 0.5) * PI / 180.0)
            val dx = (p2.lng - p1.lng) * latScale
            val dy = p2.lat - p1.lat
            val segSq = dx * dx + dy * dy

            val t = if (segSq > 0.0) {
                val px = (target.lng - p1.lng) * latScale
                val py = target.lat - p1.lat
                ((px * dx + py * dy) / segSq).coerceIn(0.0, 1.0)
            } else {
                0.0
            }

            val projected = GeoPoint(
                lat = p1.lat + t * (p2.lat - p1.lat),
                lng = p1.lng + t * (p2.lng - p1.lng),
            )
            val dist = haversineMeters(target, projected)
            if (dist < bestDist) {
                bestDist = dist
                bestPoint = projected
                bestDistAlong = accumulatedLen + t * segLen
            }
            accumulatedLen += segLen
        }

        return PolylineProjection(
            fraction = (bestDistAlong / totalLen).coerceIn(0.0, 1.0),
            closestPoint = bestPoint,
            distanceMeters = bestDist,
        )
    }

    /**
     * Computes sub-segment length in meters between normalized fractions along a polyline.
     */
    fun subDistanceMeters(points: List<GeoPoint>, fracA: Double, fracB: Double): Int {
        val total = totalPolylineMeters(points)
        val delta = (fracB - fracA).coerceIn(0.0, 1.0)
        return (total * delta).roundToInt()
    }

    /**
     * Generates intermediate interpolated points between origin and destination when no external API is set.
     */
    fun interpolateLine(origin: GeoPoint, destination: GeoPoint, segments: Int = 8): List<GeoPoint> {
        return (0..segments).map { step ->
            val t = step.toDouble() / segments.toDouble()
            GeoPoint(
                lat = origin.lat + t * (destination.lat - origin.lat),
                lng = origin.lng + t * (destination.lng - origin.lng),
            )
        }
    }

    /**
     * Encodes coordinates into Google Encoded Polyline format (1e5 precision).
     */
    fun encodePolyline(points: List<GeoPoint>): String {
        val result = StringBuilder()
        var lastLat = 0
        var lastLng = 0
        for (point in points) {
            val lat = (point.lat * 1e5).roundToInt()
            val lng = (point.lng * 1e5).roundToInt()
            encodeSignedValue(lat - lastLat, result)
            encodeSignedValue(lng - lastLng, result)
            lastLat = lat
            lastLng = lng
        }
        return result.toString()
    }

    /**
     * Decodes a Google Encoded Polyline string back into WGS-84 coordinates.
     */
    fun decodePolyline(encoded: String): List<GeoPoint> {
        val points = mutableListOf<GeoPoint>()
        var index = 0
        var lat = 0
        var lng = 0
        while (index < encoded.length) {
            val (dLat, nextIdxAfterLat) = decodeSignedValue(encoded, index)
            index = nextIdxAfterLat
            lat += dLat
            if (index >= encoded.length) break
            val (dLng, nextIdxAfterLng) = decodeSignedValue(encoded, index)
            index = nextIdxAfterLng
            lng += dLng
            points.add(GeoPoint(lat / 1e5, lng / 1e5))
        }
        return points
    }

    private fun encodeSignedValue(value: Int, out: StringBuilder) {
        var v = if (value < 0) (value shl 1).inv() else (value shl 1)
        while (v >= 0x20) {
            out.append(((0x20 or (v and 0x1f)) + 63).toChar())
            v = v ushr 5
        }
        out.append((v + 63).toChar())
    }

    private fun decodeSignedValue(encoded: String, startIndex: Int): Pair<Int, Int> {
        var index = startIndex
        var shift = 0
        var result = 0
        while (index < encoded.length) {
            val b = encoded[index++].code - 63
            result = result or ((b and 0x1f) shl shift)
            shift += 5
            if (b < 0x20) break
        }
        val delta = if ((result and 1) != 0) (result ushr 1).inv() else (result ushr 1)
        return delta to index
    }
}
