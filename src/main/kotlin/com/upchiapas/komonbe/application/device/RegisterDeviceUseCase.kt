package com.upchiapas.komonbe.application.device

import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.DeviceRegistration
import com.upchiapas.komonbe.domain.port.DeviceRepositoryPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Associates the caller's mobile device / FCM token with their authenticated session.
 */
class RegisterDeviceUseCase(
    private val deviceRepo: DeviceRepositoryPort,
    private val userRepo: UserRepositoryPort,
) {
    suspend operator fun invoke(
        userId: Int,
        deviceToken: String,
        platform: String?,
        deviceName: String?,
    ): DeviceRegistration {
        val cleanToken = deviceToken.trim()
        if (cleanToken.isBlank()) {
            throw ValidationException(
                message = "El token del dispositivo no puede estar vacío",
                fieldErrors = mapOf("deviceToken" to "Token FCM inválido"),
            )
        }
        userRepo.findById(userId)
            ?: throw NotFoundException("Usuario no encontrado", code = "USER_NOT_FOUND")

        val cleanPlatform = platform?.trim()?.takeIf { it.isNotBlank() }?.uppercase() ?: "ANDROID"
        val cleanName = deviceName?.trim()?.takeIf { it.isNotBlank() } ?: "Android Device"

        userRepo.updateFcmToken(userId, cleanToken)
        return deviceRepo.upsertDevice(
            userId = userId,
            deviceToken = cleanToken,
            platform = cleanPlatform,
            deviceName = cleanName,
        )
    }
}
