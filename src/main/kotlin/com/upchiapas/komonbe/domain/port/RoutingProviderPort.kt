package com.upchiapas.komonbe.domain.port

import com.upchiapas.komonbe.domain.model.ComputedPolyline
import com.upchiapas.komonbe.domain.model.GeoPoint

/**
 * Outbound provider port for route polyline, distance, and duration calculation across
 * origin, optional intermediate stops (`waypoints`), and destination.
 */
interface RoutingProviderPort {
    suspend fun computeRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        waypoints: List<GeoPoint> = emptyList(),
    ): ComputedPolyline
}
