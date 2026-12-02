package com.upchiapas.komonbe.application.routes

import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.model.TripRoute
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort

class GetRouteDetailsUseCase(
    private val routeRepo: RouteRepositoryPort,
) {
    suspend operator fun invoke(routeId: Int): TripRoute {
        return routeRepo.findById(routeId)
            ?: throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")
    }
}
