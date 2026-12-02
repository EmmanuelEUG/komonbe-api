package com.upchiapas.komonbe.domain.port

import com.upchiapas.komonbe.domain.model.DriverRouteWithBookings
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.GeoSearchFilter
import com.upchiapas.komonbe.domain.model.RouteMatch
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.model.TripRoute

/**
 * Outbound persistence and PostGIS spatial search port for carpool routes.
 */
interface RouteRepositoryPort {
    suspend fun save(route: TripRoute, polylinePoints: List<GeoPoint>): TripRoute
    suspend fun findById(routeId: Int): TripRoute?
    suspend fun findDriverRoutesWithBookings(driverId: Int): List<DriverRouteWithBookings>
    suspend fun updateStatus(routeId: Int, status: RouteStatus): TripRoute
    suspend fun searchNearby(filter: GeoSearchFilter): List<RouteMatch>
}
