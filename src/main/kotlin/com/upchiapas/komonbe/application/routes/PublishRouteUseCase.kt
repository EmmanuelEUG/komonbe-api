package com.upchiapas.komonbe.application.routes

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.model.TripRoute
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort
import com.upchiapas.komonbe.domain.port.RoutingProviderPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import com.upchiapas.komonbe.domain.service.FareProrationService
import java.time.Instant

/**
 * Command payload for publishing a new carpool route.
 */
data class PublishRouteCommand(
    val driverId: Int,
    val originName: String,
    val destinationName: String,
    val origin: GeoPoint,
    val destination: GeoPoint,
    val departureTime: Instant,
    val availableSeats: Int,
    val waypoints: List<GeoPoint> = emptyList(),
)

/**
 * Publishes an active driver route after verifying vehicle registration, future departure time,
 * seat capacity bounds, and immutable backend TCO proration.
 */
class PublishRouteUseCase(
    private val userRepo: UserRepositoryPort,
    private val routeRepo: RouteRepositoryPort,
    private val routingProvider: RoutingProviderPort,
) {
    suspend operator fun invoke(command: PublishRouteCommand): TripRoute {
        val driver = userRepo.findById(command.driverId)
            ?: throw AuthorizationException("Conductor no encontrado")
        if (driver.role != UserRole.DRIVER) {
            throw AuthorizationException("Solo usuarios con rol conductor pueden publicar rutas")
        }

        val vehicle = driver.vehicle
            ?: throw ValidationException("Debes registrar un vehículo antes de publicar una ruta", code = "MISSING_VEHICLE")

        val errors = mutableMapOf<String, String>()
        if (command.originName.isBlank()) errors["originName"] = "El nombre de origen es obligatorio"
        if (command.destinationName.isBlank()) errors["destinationName"] = "El nombre de destino es obligatorio"
        if (!command.departureTime.isAfter(Instant.now())) {
            errors["departureTime"] = "La hora de salida debe ser posterior a la hora actual"
        }
        if (command.availableSeats !in 1..vehicle.passengerCapacity) {
            errors["availableSeats"] =
                "Los asientos ofertados deben estar entre 1 y la capacidad del vehículo (${vehicle.passengerCapacity})"
        }
        if (command.waypoints.size > 26) {
            errors["waypoints"] = "Puedes agregar máximo 26 puntos intermedios (A-Z)"
        }
        if ((listOf(command.origin) + command.waypoints + command.destination)
                .any { it.lat !in -90.0..90.0 || it.lng !in -180.0..180.0 }
        ) {
            errors["waypoints"] = "Alguna coordenada de origen, desvío o destino es inválida"
        }
        if (errors.isNotEmpty()) {
            throw ValidationException(errors.values.first(), fieldErrors = errors)
        }

        val computed = routingProvider.computeRoute(command.origin, command.destination, command.waypoints)
        if (computed.distanceMeters < 100) {
            throw ValidationException("La distancia mínima de la ruta debe ser al menos 100 metros")
        }

        val fare = FareProrationService.calculate(computed.distanceMeters, vehicle.passengerCapacity)
        val route = TripRoute(
            driverId = driver.id,
            driverName = driver.fullName,
            vehicleLabel = vehicle.displayLabel(),
            vehicleCapacity = vehicle.passengerCapacity,
            originName = command.originName.trim(),
            destinationName = command.destinationName.trim(),
            origin = command.origin,
            destination = command.destination,
            encodedPolyline = computed.encodedPolyline,
            distanceMeters = computed.distanceMeters,
            durationSeconds = computed.durationSeconds,
            departureTime = command.departureTime,
            totalSeatsOffered = command.availableSeats,
            availableSeats = command.availableSeats,
            driverContribution = fare.driverContribution,
            serviceFee = fare.serviceFee,
            totalSeatPrice = fare.totalAmount,
            status = RouteStatus.ACTIVE,
        )

        return routeRepo.save(route, computed.points)
    }
}
