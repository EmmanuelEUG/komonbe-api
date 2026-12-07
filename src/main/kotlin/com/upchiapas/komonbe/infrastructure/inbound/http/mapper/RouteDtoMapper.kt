package com.upchiapas.komonbe.infrastructure.inbound.http.mapper

import com.upchiapas.komonbe.application.routes.PublishRouteCommand
import com.upchiapas.komonbe.application.routes.RoutePreviewResult
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.DriverRouteWithBookings
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.RouteMatch
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.model.TripRoute
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateRouteRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.DriverPassengerBookingDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.DriverRouteWithBookingsDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RoutePreviewResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RouteSearchResultDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.TripRouteResponseDto
import java.time.Instant
import kotlin.math.round

fun RoutePreviewResult.toResponse(): RoutePreviewResponseDto = RoutePreviewResponseDto(
    encodedPolyline = encodedPolyline,
    distanceMeters = distanceMeters,
    durationSeconds = durationSeconds,
    estimatedTotalTco = fare.estimatedTotalTco,
    driverContributionPerSeat = fare.driverContribution,
    serviceFeePerSeat = fare.serviceFee,
    totalSeatPrice = fare.totalAmount,
)

fun CreateRouteRequestDto.toCommand(driverId: Int): PublishRouteCommand {
    val parsedDeparture = parseIsoInstant(departureTime, "departureTime")
    return PublishRouteCommand(
        driverId = driverId,
        originName = originName,
        destinationName = destinationName,
        origin = GeoPoint(originLat, originLng),
        destination = GeoPoint(destinationLat, destinationLng),
        departureTime = parsedDeparture,
        availableSeats = availableSeats,
        waypoints = waypoints.map { GeoPoint(it.lat, it.lng) },
    )
}

fun TripRoute.toResponse(): TripRouteResponseDto = TripRouteResponseDto(
    id = id,
    driverId = driverId,
    driverName = driverName,
    vehicleLabel = vehicleLabel,
    originName = originName,
    destinationName = destinationName,
    encodedPolyline = encodedPolyline,
    distanceKm = round((distanceMeters / 1000.0) * 100.0) / 100.0,
    durationSeconds = durationSeconds,
    departureTime = departureTime.toString(),
    estimatedArrivalTime = estimatedArrivalTime().toString(),
    totalSeatsOffered = totalSeatsOffered,
    availableSeats = availableSeats,
    fullRouteDriverContribution = driverContribution,
    fullRouteServiceFee = serviceFee,
    fullRouteSeatPrice = totalSeatPrice,
    status = status.name,
)

fun DriverRouteWithBookings.toResponse(): DriverRouteWithBookingsDto = DriverRouteWithBookingsDto(
    route = route.toResponse(),
    passengers = bookings.map { booking ->
        DriverPassengerBookingDto(
            bookingId = booking.id,
            passengerName = booking.passengerName,
            pickupLabel = booking.pickupLabel,
            dropoffLabel = booking.dropoffLabel,
            pickupLat = booking.pickupPoint.lat,
            pickupLng = booking.pickupPoint.lng,
            dropoffLat = booking.dropoffPoint.lat,
            dropoffLng = booking.dropoffPoint.lng,
            subDistanceKm = booking.subDistanceKm(),
            driverContribution = booking.driverContribution,
            totalAmount = booking.amount,
            status = booking.status.name,
        )
    },
)

fun RouteMatch.toResponse(): RouteSearchResultDto = RouteSearchResultDto(
    routeId = routeId,
    driverName = driverName,
    vehicleLabel = vehicleLabel,
    originName = originName,
    destinationName = destinationName,
    encodedPolyline = encodedPolyline,
    departureTime = departureTime.toString(),
    estimatedPickupTime = estimatedPickupTime.toString(),
    estimatedDropoffTime = estimatedDropoffTime.toString(),
    pickupLat = pickupPoint.lat,
    pickupLng = pickupPoint.lng,
    dropoffLat = dropoffPoint.lat,
    dropoffLng = dropoffPoint.lng,
    walkToPickupMeters = walkToPickupMeters,
    walkFromDropoffMeters = walkFromDropoffMeters,
    subDistanceKm = subDistanceKm,
    availableSeats = availableSeats,
    driverContribution = driverContribution,
    serviceFee = serviceFee,
    totalSeatPrice = totalSeatPrice,
)

fun parseRouteStatus(raw: String): RouteStatus =
    runCatching { RouteStatus.valueOf(raw.trim().uppercase()) }
        .getOrElse {
            throw ValidationException(
                message = "Estado de ruta inválido. Usa IN_PROGRESS, COMPLETED o CANCELLED",
                fieldErrors = mapOf("status" to "Valor no soportado"),
            )
        }

fun parseIsoInstant(value: String, fieldName: String): Instant =
    runCatching { Instant.parse(value.trim()) }
        .getOrElse {
            throw ValidationException(
                message = "Formato de fecha inválido en $fieldName. Usa ISO-8601 UTC (ej. 2026-11-28T12:30:00Z)",
                fieldErrors = mapOf(fieldName to "Formato ISO-8601 inválido"),
            )
        }
