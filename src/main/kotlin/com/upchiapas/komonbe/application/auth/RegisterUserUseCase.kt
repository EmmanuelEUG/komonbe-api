package com.upchiapas.komonbe.application.auth

import com.upchiapas.komonbe.domain.exception.ConflictException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.User
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.model.Vehicle
import com.upchiapas.komonbe.domain.port.PasswordHasherPort
import com.upchiapas.komonbe.domain.port.TokenProviderPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Vehicle data supplied when registering a driver account.
 */
data class VehicleCommand(
    val brand: String,
    val model: String,
    val plates: String,
    val passengerCapacity: Int,
)

/**
 * Input command to register a new KomonBe user with any valid global email.
 */
data class RegisterCommand(
    val fullName: String,
    val email: String,
    val password: String,
    val role: UserRole,
    val vehicle: VehicleCommand? = null,
)

/**
 * Authentication outcome containing signed JWT and persisted user profile.
 */
data class AuthResult(
    val accessToken: String,
    val expiresInSeconds: Long,
    val user: User,
)

/**
 * Registers a user globally without institutional email restrictions and issues an initial JWT.
 */
class RegisterUserUseCase(
    private val userRepo: UserRepositoryPort,
    private val passwordHasher: PasswordHasherPort,
    private val tokenProvider: TokenProviderPort,
) {
    private val emailRegex = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    suspend operator fun invoke(command: RegisterCommand): AuthResult {
        val fieldErrors = mutableMapOf<String, String>()
        val cleanName = command.fullName.trim()
        val cleanEmail = command.email.trim().lowercase()

        if (cleanName.length < 2) {
            fieldErrors["fullName"] = "Ingresa tu nombre completo (mínimo 2 caracteres)"
        }
        if (!emailRegex.matches(cleanEmail)) {
            fieldErrors["email"] = "El formato del correo electrónico no es válido"
        }
        if (command.password.length < 8) {
            fieldErrors["password"] = "La contraseña debe tener al menos 8 caracteres"
        }

        val vehicleEntity = if (command.role == UserRole.DRIVER) {
            val v = command.vehicle
            if (v == null) {
                fieldErrors["vehicle"] = "Los datos del vehículo son obligatorios para conductores"
                null
            } else {
                if (v.brand.isBlank()) fieldErrors["vehicle.brand"] = "La marca del vehículo es obligatoria"
                if (v.model.isBlank()) fieldErrors["vehicle.model"] = "El modelo del vehículo es obligatorio"
                if (v.plates.isBlank()) fieldErrors["vehicle.plates"] = "Las placas del vehículo son obligatorias"
                if (v.passengerCapacity !in 1..4) {
                    fieldErrors["vehicle.passengerCapacity"] = "La capacidad de pasajeros debe ser entre 1 y 4"
                }
                Vehicle(
                    brand = v.brand.trim(),
                    model = v.model.trim(),
                    plates = v.plates.trim().uppercase(),
                    passengerCapacity = v.passengerCapacity,
                )
            }
        } else {
            null
        }

        if (fieldErrors.isNotEmpty()) {
            throw ValidationException(
                message = fieldErrors.values.first(),
                code = "INVALID_REGISTRATION_DATA",
                fieldErrors = fieldErrors,
            )
        }

        userRepo.findByEmail(cleanEmail)?.let {
            throw ConflictException(
                message = "Este correo electrónico ya está registrado en KomonBe",
                code = "DUPLICATE_EMAIL",
            )
        }

        val hashed = passwordHasher.hash(command.password)
        val savedUser = userRepo.saveNewUser(
            user = User(
                fullName = cleanName,
                email = cleanEmail,
                passwordHash = hashed,
                role = command.role,
            ),
            vehicle = vehicleEntity,
        )

        val token = tokenProvider.generateToken(savedUser)
        return AuthResult(
            accessToken = token,
            expiresInSeconds = tokenProvider.expiresInSeconds,
            user = savedUser,
        )
    }
}
