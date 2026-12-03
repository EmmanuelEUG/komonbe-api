package com.upchiapas.komonbe.application.realtime

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.model.LiveDriverLocation
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.RealtimeEventPort
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort

/**
 * Returns the latest cached GPS location for a route only to its driver or booked passengers.
 */
class GetLiveRouteLocationUseCase(
    private val routeRepo: RouteRepositoryPort,
    private val bookingRepo: BookingRepositoryPort,
    private val realtimePort: RealtimeEventPort,
) {
    suspend operator fun invoke(routeId: Int, requesterId: Int): LiveDriverLocation {
        val route = routeRepo.findById(routeId)
            ?: throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")

        val isAuthorized = route.driverId == requesterId ||
            bookingRepo.findActiveBookingsByRouteId(routeId).any { it.passengerId == requesterId }
        if (!isAuthorized) {
            throw AuthorizationException("Solo participantes de la ruta pueden consultar la ubicación en vivo")
        }

        return realtimePort.getLatestDriverLocation(routeId)
            ?: throw NotFoundException(
                "Aún no hay transmisión GPS activa para esta ruta",
                code = "LIVE_LOCATION_NOT_FOUND",
            )
    }
}
