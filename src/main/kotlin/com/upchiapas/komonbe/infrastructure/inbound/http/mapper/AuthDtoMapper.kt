package com.upchiapas.komonbe.infrastructure.inbound.http.mapper

import com.upchiapas.komonbe.application.auth.AuthResult
import com.upchiapas.komonbe.application.auth.RegisterCommand
import com.upchiapas.komonbe.application.auth.VehicleCommand
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.User
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.model.UserStats
import com.upchiapas.komonbe.domain.model.Vehicle
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.AuthResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterVehicleRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UserDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UserProfileResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UserStatsDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.VehicleDto

fun RegisterRequestDto.toCommand(): RegisterCommand {
    val parsedRole = runCatching { UserRole.valueOf(role.trim().uppercase()) }
        .getOrElse {
            throw ValidationException(
                message = "Rol inválido. Usa DRIVER o PASSENGER",
                fieldErrors = mapOf("role" to "Debe ser DRIVER o PASSENGER"),
            )
        }
    return RegisterCommand(
        fullName = fullName,
        email = email,
        password = password,
        role = parsedRole,
        vehicle = vehicle?.toCommand(),
    )
}

fun RegisterVehicleRequestDto.toCommand(): VehicleCommand = VehicleCommand(
    brand = brand,
    model = model,
    plates = plates,
    passengerCapacity = passengerCapacity,
)

fun Vehicle.toDto(): VehicleDto = VehicleDto(
    id = id,
    brand = brand,
    model = model,
    plates = plates,
    passengerCapacity = passengerCapacity,
)

fun User.toDto(): UserDto = UserDto(
    id = id,
    fullName = fullName,
    email = email,
    role = role.name,
    vehicle = vehicle?.toDto(),
)

fun AuthResult.toResponse(): AuthResponseDto = AuthResponseDto(
    accessToken = accessToken,
    tokenType = "Bearer",
    expiresInSeconds = expiresInSeconds,
    user = user.toDto(),
)

fun Pair<User, UserStats>.toProfileResponse(): UserProfileResponseDto {
    val (user, stats) = this
    return UserProfileResponseDto(
        id = user.id,
        fullName = user.fullName,
        email = user.email,
        role = user.role.name,
        vehicle = user.vehicle?.toDto(),
        stats = UserStatsDto(
            totalTripsAsDriver = stats.totalTripsAsDriver,
            totalTripsAsPassenger = stats.totalTripsAsPassenger,
        ),
    )
}
