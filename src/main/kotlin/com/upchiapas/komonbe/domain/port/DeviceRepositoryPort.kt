package com.upchiapas.komonbe.domain.port

import com.upchiapas.komonbe.domain.model.DeviceRegistration

/**
 * Outbound persistence port for associating/deactivating push devices per user session.
 */
interface DeviceRepositoryPort {
    suspend fun upsertDevice(
        userId: Int,
        deviceToken: String,
        platform: String,
        deviceName: String,
    ): DeviceRegistration

    suspend fun deactivateUserDevices(userId: Int): Int
}
