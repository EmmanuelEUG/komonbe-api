package com.upchiapas.komonbe.application.routes

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.GeoSearchFilter
import com.upchiapas.komonbe.domain.model.RouteMatch
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Searches active routes matching a passenger's intermediate boarding/drop-off points and arrival target.
 */
class SearchRoutesUseCase(
    private val userRepo: UserRepositoryPort,
    private val routeRepo: RouteRepositoryPort,
) {
    suspend operator fun invoke(passengerId: Int, filter: GeoSearchFilter): List<RouteMatch> {
        val user = userRepo.findById(passengerId)
            ?: throw AuthorizationException("Sesión de pasajero no válida")
        if (user.role != UserRole.PASSENGER) {
            throw AuthorizationException("Solo usuarios con rol pasajero pueden buscar rutas")
        }

        if (filter.maxWalkMeters !in 100..2000) {
            throw ValidationException("El radio de caminata (maxWalkMeters) debe estar entre 100 y 2000 metros")
        }
        if (filter.requestedSeats !in 1..4) {
            throw ValidationException("La cantidad de asientos solicitados debe estar entre 1 y 4")
        }

        return routeRepo.searchNearby(filter)
    }
}
