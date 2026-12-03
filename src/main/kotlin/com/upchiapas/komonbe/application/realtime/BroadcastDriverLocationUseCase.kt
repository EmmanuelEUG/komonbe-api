package com.upchiapas.komonbe.application.realtime

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.LiveDriverLocation
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.RealtimeEventPort
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort
import java.time.Instant

/**
 * Validates driver ownership and IN_PROGRESS state before broadcasting live GPS telemetry
 * over WebSockets exclusively to booked passengers on the active route.
 */
class BroadcastDriverLocationUseCase(
    private val routeRepo: RouteRepositoryPort,
    private val bookingRepo: BookingRepositoryPort,
    private val realtimePort: RealtimeEventPort,
) {
    suspend operator fun invoke(
        driverId: Int,
        routeId: Int,
        lat: Double,
        lng: Double,
        speedKmh: Double = 0.0,
        heading: Double = 0.0,
    ): LiveDriverLocation {
        if (lat !in -90.0..90.0 || lng !in -180.0..180.0 || lat.isNaN() || lng.isNaN()) {
            throw ValidationException("Coordenadas GPS fuera de rango válido", code = "INVALID_GPS_COORDINATES")
        }

        val route = routeRepo.findById(routeId)
            ?: throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")

        if (route.driverId != driverId) {
            throw AuthorizationException("Solo el conductor propietario puede transmitir la ubicación GPS")
        }
        if (route.status != RouteStatus.IN_PROGRESS) {
            throw ValidationException(
                "El monitoreo GPS en vivo solo opera cuando la ruta está en progreso",
                code = "INVALID_ROUTE_STATUS",
            )
        }

        val passengerIds = bookingRepo.findActiveBookingsByRouteId(routeId)
            .map { it.passengerId }
            .distinct()

        val telemetry = LiveDriverLocation(
            routeId = routeId,
            driverId = driverId,
            point = GeoPoint(lat = lat, lng = lng),
            speedKmh = speedKmh.coerceAtLeast(0.0),
            heading = heading,
            timestamp = Instant.now(),
        )
        realtimePort.broadcastDriverLocation(passengerIds, telemetry)
        return telemetry
    }
}
