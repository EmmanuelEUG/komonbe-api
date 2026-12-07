package com.upchiapas.komonbe.infrastructure.outbound.persistence

import com.upchiapas.komonbe.domain.model.DeviceRegistration
import com.upchiapas.komonbe.domain.port.DeviceRepositoryPort
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/**
 * Thread-safe in-memory implementation of DeviceRepositoryPort.
 */
class InMemoryDeviceRepository(
    private val store: InMemoryPersistenceStore,
) : DeviceRepositoryPort {
    override suspend fun upsertDevice(
        userId: Int,
        deviceToken: String,
        platform: String,
        deviceName: String,
    ): DeviceRegistration = store.lock.withLock {
        val now = Instant.now()
        store.devices.entries.forEach { entry ->
            if (entry.value.userId == userId) {
                store.devices[entry.key] = entry.value.copy(active = false, updatedAt = now)
            }
        }
        val existing = store.devices.values.firstOrNull {
            it.userId == userId && it.deviceToken == deviceToken
        }
        val id = existing?.id ?: store.deviceSeq.getAndIncrement()
        val saved = DeviceRegistration(
            id = id,
            userId = userId,
            deviceToken = deviceToken,
            platform = platform,
            deviceName = deviceName,
            active = true,
            updatedAt = now,
        )
        store.devices[id] = saved
        saved
    }

    override suspend fun deactivateUserDevices(userId: Int): Int = store.lock.withLock {
        var count = 0
        val now = Instant.now()
        store.devices.entries.forEach { entry ->
            if (entry.value.userId == userId && entry.value.active) {
                store.devices[entry.key] = entry.value.copy(active = false, updatedAt = now)
                count++
            }
        }
        count
    }
}
