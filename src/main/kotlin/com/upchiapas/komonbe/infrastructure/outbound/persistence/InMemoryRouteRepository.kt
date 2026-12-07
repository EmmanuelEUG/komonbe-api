package com.upchiapas.komonbe.infrastructure.outbound.persistence

import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.DriverRouteWithBookings
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.GeoSearchFilter
import com.upchiapas.komonbe.domain.model.RouteMatch
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.model.TripRoute
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort
import com.upchiapas.komonbe.domain.service.FareProrationService
import com.upchiapas.komonbe.domain.service.GeoSpatialMath
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure-Kotlin geospatial in-memory implementation of RouteRepositoryPort mirroring PostGIS rules.
 */
class InMemoryRouteRepository(
    private val store: InMemoryPersistenceStore,
) : RouteRepositoryPort {

    override suspend fun save(route: TripRoute, polylinePoints: List<GeoPoint>): TripRoute = store.lock.withLock {
        val id = store.routeSeq.getAndIncrement()
        val saved = route.copy(id = id)
        store.routes[id] = saved
        store.routePolylines[id] = polylinePoints
        saved
    }

    override suspend fun findById(routeId: Int): TripRoute? = store.lock.withLock {
        store.routes[routeId]
    }

    override suspend fun findDriverRoutesWithBookings(driverId: Int): List<DriverRouteWithBookings> =
        store.lock.withLock {
            store.routes.values
                .filter { it.driverId == driverId }
                .sortedBy { it.departureTime }
                .map { route ->
                    val routeBookings = store.bookings.values
                        .filter {
                            it.routeId == route.id &&
                                it.status != BookingStatus.CANCELLED &&
                                it.status != BookingStatus.FAILED &&
                                it.status != BookingStatus.REFUNDED
                        }
                        .sortedBy { it.createdAt }
                    DriverRouteWithBookings(route = route, bookings = routeBookings)
                }
        }

    override suspend fun updateStatus(routeId: Int, status: RouteStatus): TripRoute = store.lock.withLock {
        val current = store.routes[routeId]
            ?: throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")
        val updated = current.copy(status = status)
        store.routes[routeId] = updated
        updated
    }

    override suspend fun searchNearby(filter: GeoSearchFilter): List<RouteMatch> = store.lock.withLock {
        val now = Instant.now()
        val maxArrivalAllowed = filter.desiredArrivalTime.plusSeconds(15L * 60L)

        store.routes.values
            .filter { route ->
                route.status == RouteStatus.ACTIVE &&
                    route.availableSeats >= filter.requestedSeats &&
                    route.departureTime.isAfter(now)
            }
            .mapNotNull { route ->
                val points = store.routePolylines[route.id]
                    ?: GeoSpatialMath.decodePolyline(route.encodedPolyline).ifEmpty { listOf(route.origin, route.destination) }

                val pickupProj = GeoSpatialMath.projectPointOntoPolyline(points, filter.origin)
                val dropoffProj = GeoSpatialMath.projectPointOntoPolyline(points, filter.destination)

                val walkOrigin = pickupProj.distanceMeters.roundToInt()
                val walkDest = dropoffProj.distanceMeters.roundToInt()

                if (walkOrigin > filter.maxWalkMeters || walkDest > filter.maxWalkMeters) {
                    return@mapNotNull null
                }
                if (pickupProj.fraction >= dropoffProj.fraction) {
                    return@mapNotNull null
                }

                val estPickupTime = route.departureTime.plusSeconds(
                    (pickupProj.fraction * route.durationSeconds).roundToLong(),
                )
                val estDropoffTime = route.departureTime.plusSeconds(
                    (dropoffProj.fraction * route.durationSeconds).roundToLong(),
                )
                if (estDropoffTime.isAfter(maxArrivalAllowed)) {
                    return@mapNotNull null
                }

                // Scale sub-distance against road distanceMeters to stay aligned with Google Routes road factor
                val rawPolylineMeters = GeoSpatialMath.totalPolylineMeters(points)
                val roadScale = if (rawPolylineMeters > 0.0) route.distanceMeters / rawPolylineMeters else 1.0
                val straightSubMeters = GeoSpatialMath.subDistanceMeters(points, pickupProj.fraction, dropoffProj.fraction)
                val subDistanceMeters = max(100, (straightSubMeters * roadScale).roundToInt())

                val subFare = FareProrationService.calculate(subDistanceMeters, route.vehicleCapacity)

                val totalWalk = walkOrigin + walkDest
                val diffMin = Duration.between(filter.desiredArrivalTime, estDropoffTime).seconds / 60.0
                val timePenalty = if (diffMin <= 0.0) abs(diffMin) else diffMin * 4.0
                val rankScore = (0.60 * (totalWalk / 100.0)) + (0.40 * timePenalty)

                RouteMatch(
                    routeId = route.id,
                    driverName = route.driverName,
                    vehicleLabel = route.vehicleLabel,
                    originName = route.originName,
                    destinationName = route.destinationName,
                    encodedPolyline = route.encodedPolyline,
                    departureTime = route.departureTime,
                    estimatedPickupTime = estPickupTime,
                    estimatedDropoffTime = estDropoffTime,
                    pickupPoint = pickupProj.closestPoint,
                    dropoffPoint = dropoffProj.closestPoint,
                    walkToPickupMeters = walkOrigin,
                    walkFromDropoffMeters = walkDest,
                    subDistanceKm = round((subDistanceMeters / 1000.0) * 100.0) / 100.0,
                    availableSeats = route.availableSeats,
                    driverContribution = subFare.driverContribution,
                    serviceFee = subFare.serviceFee,
                    totalSeatPrice = subFare.totalAmount,
                    rankScore = rankScore,
                )
            }
            .sortedBy { it.rankScore }
            .take(10)
    }
}
