package com.upchiapas.komonbe.domain.port

import com.upchiapas.komonbe.domain.model.ComputedPolyline
import com.upchiapas.komonbe.domain.model.GeoPoint

/**
 * Outbound provider port for route polyline, distance, and duration calculation.
 */
interface RoutingProviderPort {
    suspend fun computeRoute(origin: GeoPoint, destination: GeoPoint): ComputedPolyline
}
