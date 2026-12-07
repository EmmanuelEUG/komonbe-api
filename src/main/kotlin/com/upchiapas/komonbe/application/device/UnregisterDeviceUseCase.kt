package com.upchiapas.komonbe.application.device

import com.upchiapas.komonbe.domain.port.DeviceRepositoryPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Deactivates the caller's push device registrations and clears their FCM token upon logout.
 */
class UnregisterDeviceUseCase(
    private val deviceRepo: DeviceRepositoryPort,
    private val userRepo: UserRepositoryPort,
) {
    suspend operator fun invoke(userId: Int): Int {
        userRepo.updateFcmToken(userId, null)
        return deviceRepo.deactivateUserDevices(userId)
    }
}
