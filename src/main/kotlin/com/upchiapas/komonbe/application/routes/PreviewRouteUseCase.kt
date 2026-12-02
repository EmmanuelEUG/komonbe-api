package com.upchiapas.komonbe.application.routes

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.RoutingProviderPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import com.upchiapas.komonbe.domain.service.FareBreakdown
import com.upchiapas.komonbe.domain.service.FareProrationService

/**
 * Preview result returning route geometry and immutable non-profit reimbursement before publishing.
 */
data class RoutePreviewResult(
    val encodedPolyline: String,
    val distanceMeters: Int,
    val durationSeconds: Int,
    val fare: FareBreakdown,
)

/**
 * Previews polyline distance, duration, and collaborative TCO reimbursement for a driver.
 */
class PreviewRouteUseCase(
    private val userRepo: UserRepositoryPort,
    private val routingProvider: RoutingProviderPort,
) {
    suspend operator fun invoke(driverId: Int, origin: GeoPoint, destination: GeoPoint): RoutePreviewResult {
        val user = userRepo.findById(driverId)
            ?: throw AuthorizationException("Sesión no válida")
        if (user.role != UserRole.DRIVER) {
            throw AuthorizationException("Solo los conductores pueden previsualizar rutas")
        }
        val vehicle = user.vehicle
            ?: throw ValidationException("Debes registrar un vehículo antes de calcular una ruta", code = "MISSING_VEHICLE")

        validateCoordinates(origin, destination)

        val computed = routingProvider.computeRoute(origin, destination)
        val fare = FareProrationService.calculate(computed.distanceMeters, vehicle.passengerCapacity)
        return RoutePreviewResult(
            encodedPolyline = computed.encodedPolyline,
            distanceMeters = computed.distanceMeters,
            durationSeconds = computed.durationSeconds,
            fare = fare,
        )
    }

    private fun validateCoordinates(origin: GeoPoint, destination: GeoPoint) {
        if (origin.lat !in -90.0..90.0 || origin.lng !in -180.0..180.0 ||
            destination.lat !in -90.0..90.0 || destination.lng !in -180.0..180.0
        ) {
            throw ValidationException("Las coordenadas de origen o destino no son válidas")
        }
    }
}
