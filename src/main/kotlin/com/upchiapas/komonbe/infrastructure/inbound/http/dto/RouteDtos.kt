package com.upchiapas.komonbe.infrastructure.inbound.http.dto

import kotlinx.serialization.Serializable

@Serializable
data class WaypointDto(
    val lat: Double,
    val lng: Double,
)

@Serializable
data class RoutePreviewRequestDto(
    val originLat: Double,
    val originLng: Double,
    val destinationLat: Double,
    val destinationLng: Double,
    val waypoints: List<WaypointDto> = emptyList(),
)

@Serializable
data class RoutePreviewResponseDto(
    val encodedPolyline: String,
    val distanceMeters: Int,
    val durationSeconds: Int,
    val estimatedTotalTco: Double,
    val driverContributionPerSeat: Double,
    val serviceFeePerSeat: Double,
    val totalSeatPrice: Double,
)

@Serializable
data class CreateRouteRequestDto(
    val originName: String,
    val destinationName: String,
    val originLat: Double,
    val originLng: Double,
    val destinationLat: Double,
    val destinationLng: Double,
    val departureTime: String,
    val availableSeats: Int,
    val waypoints: List<WaypointDto> = emptyList(),
)

@Serializable
data class TripRouteResponseDto(
    val id: Int,
    val driverId: Int,
    val driverName: String,
    val vehicleLabel: String,
    val originName: String,
    val destinationName: String,
    val encodedPolyline: String,
    val distanceKm: Double,
    val durationSeconds: Int,
    val departureTime: String,
    val estimatedArrivalTime: String,
    val totalSeatsOffered: Int,
    val availableSeats: Int,
    val fullRouteDriverContribution: Double,
    val fullRouteServiceFee: Double,
    val fullRouteSeatPrice: Double,
    val status: String,
)

@Serializable
data class DriverPassengerBookingDto(
    val bookingId: Int,
    val passengerName: String,
    val pickupLabel: String,
    val dropoffLabel: String,
    val pickupLat: Double,
    val pickupLng: Double,
    val dropoffLat: Double,
    val dropoffLng: Double,
    val subDistanceKm: Double,
    val driverContribution: Double,
    val totalAmount: Double,
    val status: String,
)

@Serializable
data class DriverRouteWithBookingsDto(
    val route: TripRouteResponseDto,
    val passengers: List<DriverPassengerBookingDto>,
)

@Serializable
data class UpdateRouteStatusRequestDto(
    val status: String,
)

@Serializable
data class RouteSearchResultDto(
    val routeId: Int,
    val driverName: String,
    val vehicleLabel: String,
    val originName: String,
    val destinationName: String,
    val encodedPolyline: String,
    val departureTime: String,
    val estimatedPickupTime: String,
    val estimatedDropoffTime: String,
    val pickupLat: Double,
    val pickupLng: Double,
    val dropoffLat: Double,
    val dropoffLng: Double,
    val walkToPickupMeters: Int,
    val walkFromDropoffMeters: Int,
    val subDistanceKm: Double,
    val availableSeats: Int,
    val driverContribution: Double,
    val serviceFee: Double,
    val totalSeatPrice: Double,
)
