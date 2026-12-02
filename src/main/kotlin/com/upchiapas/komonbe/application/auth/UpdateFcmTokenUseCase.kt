package com.upchiapas.komonbe.application.auth

import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Registers or clears the Firebase Cloud Messaging token of the active Android device.
 */
class UpdateFcmTokenUseCase(
    private val userRepo: UserRepositoryPort,
) {
    suspend operator fun invoke(userId: Int, fcmToken: String?) {
        userRepo.findById(userId)
            ?: throw NotFoundException("Usuario no encontrado", code = "USER_NOT_FOUND")
        userRepo.updateFcmToken(userId, fcmToken?.takeIf { it.isNotBlank() })
    }
}
