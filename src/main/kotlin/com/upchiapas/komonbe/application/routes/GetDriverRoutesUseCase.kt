package com.upchiapas.komonbe.application.routes

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.model.DriverRouteWithBookings
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Fetches active and in-progress routes owned by the authenticated driver with booked passengers.
 */
class GetDriverRoutesUseCase(
    private val userRepo: UserRepositoryPort,
    private val routeRepo: RouteRepositoryPort,
) {
    suspend operator fun invoke(driverId: Int): List<DriverRouteWithBookings> {
        val user = userRepo.findById(driverId)
            ?: throw AuthorizationException("Usuario no encontrado")
        if (user.role != UserRole.DRIVER) {
            throw AuthorizationException("Solo los conductores pueden consultar sus rutas publicadas")
        }
        return routeRepo.findDriverRoutesWithBookings(driverId)
    }
}
