package com.upchiapas.komonbe.domain.model

import java.time.Instant

/**
 * Geographic coordinate expressed in WGS-84 (SRID 4326).
 */
data class GeoPoint(
    val lat: Double,
    val lng: Double,
)

/**
 * Lifecycle states of a published carpool route.
 */
enum class RouteStatus {
    ACTIVE,
    FULL,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED,
}

/**
 * Computed route geometry and distance metrics returned by the routing provider.
 */
data class ComputedPolyline(
    val encodedPolyline: String,
    val points: List<GeoPoint>,
    val distanceMeters: Int,
    val durationSeconds: Int,
)

/**
 * Published driver route stored in PostgreSQL/PostGIS or local storage.
 */
data class TripRoute(
    val id: Int = 0,
    val driverId: Int,
    val driverName: String,
    val vehicleLabel: String,
    val vehicleCapacity: Int,
    val originName: String,
    val destinationName: String,
    val origin: GeoPoint,
    val destination: GeoPoint,
    val encodedPolyline: String,
    val distanceMeters: Int,
    val durationSeconds: Int,
    val departureTime: Instant,
    val totalSeatsOffered: Int,
    val availableSeats: Int,
    val driverContribution: Double,
    val serviceFee: Double,
    val totalSeatPrice: Double,
    val status: RouteStatus = RouteStatus.ACTIVE,
    val createdAt: Instant = Instant.now(),
) {
    /** Estimated arrival timestamp at destination. */
    fun estimatedArrivalTime(): Instant = departureTime.plusSeconds(durationSeconds.toLong())
}

/**
 * Parameters used by passengers to search compatible sub-segments along active routes.
 */
data class GeoSearchFilter(
    val origin: GeoPoint,
    val destination: GeoPoint,
    val desiredArrivalTime: Instant,
    val maxWalkMeters: Int = 500,
    val requestedSeats: Int = 1,
)

/**
 * Candidate route matched to a passenger's boarding and drop-off sub-segment.
 */
data class RouteMatch(
    val routeId: Int,
    val driverName: String,
    val vehicleLabel: String,
    val originName: String,
    val destinationName: String,
    val encodedPolyline: String,
    val departureTime: Instant,
    val estimatedPickupTime: Instant,
    val estimatedDropoffTime: Instant,
    val pickupPoint: GeoPoint,
    val dropoffPoint: GeoPoint,
    val walkToPickupMeters: Int,
    val walkFromDropoffMeters: Int,
    val subDistanceKm: Double,
    val availableSeats: Int,
    val driverContribution: Double,
    val serviceFee: Double,
    val totalSeatPrice: Double,
    val rankScore: Double = 0.0,
)

/**
 * Driver route bundled with all associated passenger bookings for the active routes view.
 */
data class DriverRouteWithBookings(
    val route: TripRoute,
    val bookings: List<Booking>,
)
