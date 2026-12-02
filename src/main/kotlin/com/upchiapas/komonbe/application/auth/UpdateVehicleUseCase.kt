package com.upchiapas.komonbe.application.auth

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.model.Vehicle
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Updates or registers the authenticated driver's vehicle attributes (1..4 passenger capacity).
 */
class UpdateVehicleUseCase(
    private val userRepo: UserRepositoryPort,
) {
    suspend operator fun invoke(driverId: Int, command: VehicleCommand): Vehicle {
        val user = userRepo.findById(driverId)
            ?: throw NotFoundException("Usuario no encontrado", code = "USER_NOT_FOUND")

        if (user.role != UserRole.DRIVER) {
            throw AuthorizationException("Solo los conductores pueden registrar o editar vehículo")
        }

        val errors = mutableMapOf<String, String>()
        if (command.brand.isBlank()) errors["brand"] = "La marca es obligatoria"
        if (command.model.isBlank()) errors["model"] = "El modelo es obligatorio"
        if (command.plates.isBlank()) errors["plates"] = "Las placas son obligatorias"
        if (command.passengerCapacity !in 1..4) {
            errors["passengerCapacity"] = "La capacidad de pasajeros debe ser entre 1 y 4"
        }
        if (errors.isNotEmpty()) {
            throw ValidationException(errors.values.first(), fieldErrors = errors)
        }

        return userRepo.upsertVehicle(
            driverId = driverId,
            vehicle = Vehicle(
                driverId = driverId,
                brand = command.brand.trim(),
                model = command.model.trim(),
                plates = command.plates.trim().uppercase(),
                passengerCapacity = command.passengerCapacity,
            ),
        )
    }
}
