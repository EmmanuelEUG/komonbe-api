package com.upchiapas.komonbe.infrastructure.inbound.http.dto

import kotlinx.serialization.Serializable

@Serializable
data class VehicleDto(
    val id: Int = 0,
    val brand: String,
    val model: String,
    val plates: String,
    val passengerCapacity: Int,
)

@Serializable
data class RegisterVehicleRequestDto(
    val brand: String,
    val model: String,
    val plates: String,
    val passengerCapacity: Int,
)

@Serializable
data class RegisterRequestDto(
    val fullName: String,
    val email: String,
    val password: String,
    val role: String,
    val vehicle: RegisterVehicleRequestDto? = null,
)

@Serializable
data class LoginRequestDto(
    val email: String,
    val password: String,
)

@Serializable
data class UserDto(
    val id: Int,
    val fullName: String,
    val email: String,
    val role: String,
    val vehicle: VehicleDto? = null,
)

@Serializable
data class AuthResponseDto(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val expiresInSeconds: Long,
    val user: UserDto,
)

@Serializable
data class UserStatsDto(
    val totalTripsAsDriver: Int,
    val totalTripsAsPassenger: Int,
)

@Serializable
data class UserProfileResponseDto(
    val id: Int,
    val fullName: String,
    val email: String,
    val role: String,
    val vehicle: VehicleDto? = null,
    val stats: UserStatsDto,
)

@Serializable
data class UpdateFcmTokenRequestDto(
    val fcmToken: String? = null,
)

@Serializable
data class UpdateFcmTokenResponseDto(
    val updated: Boolean,
)
