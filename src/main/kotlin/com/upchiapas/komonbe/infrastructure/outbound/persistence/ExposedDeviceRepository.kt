package com.upchiapas.komonbe.infrastructure.outbound.persistence

import com.upchiapas.komonbe.config.DatabaseFactory.dbQuery
import com.upchiapas.komonbe.domain.model.DeviceRegistration
import com.upchiapas.komonbe.domain.port.DeviceRepositoryPort
import com.upchiapas.komonbe.infrastructure.outbound.persistence.tables.UserDevicesTable
import com.upchiapas.komonbe.infrastructure.outbound.persistence.tables.UsersTable
import org.jetbrains.exposed.dao.id.EntityID
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insertAndGetId
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.time.Instant

/**
 * Exposed PostgreSQL implementation of DeviceRepositoryPort.
 */
class ExposedDeviceRepository : DeviceRepositoryPort {
    override suspend fun upsertDevice(
        userId: Int,
        deviceToken: String,
        platform: String,
        deviceName: String,
    ): DeviceRegistration = dbQuery {
        val now = Instant.now()
        val existing = UserDevicesTable.selectAll()
            .where { (UserDevicesTable.userId eq userId) and (UserDevicesTable.deviceToken eq deviceToken) }
            .singleOrNull()

        UserDevicesTable.update({ UserDevicesTable.userId eq userId }) {
            it[active] = false
        }

        val recordId = if (existing == null) {
            UserDevicesTable.insertAndGetId {
                it[UserDevicesTable.userId] = EntityID(userId, UsersTable)
                it[UserDevicesTable.deviceToken] = deviceToken
                it[UserDevicesTable.platform] = platform
                it[UserDevicesTable.deviceName] = deviceName
                it[active] = true
                it[updatedAt] = now
            }.value
        } else {
            val id = existing[UserDevicesTable.id].value
            UserDevicesTable.update({ UserDevicesTable.id eq id }) {
                it[UserDevicesTable.platform] = platform
                it[UserDevicesTable.deviceName] = deviceName
                it[active] = true
                it[updatedAt] = now
            }
            id
        }

        DeviceRegistration(
            id = recordId,
            userId = userId,
            deviceToken = deviceToken,
            platform = platform,
            deviceName = deviceName,
            active = true,
            updatedAt = now,
        )
    }

    override suspend fun deactivateUserDevices(userId: Int): Int = dbQuery {
        UserDevicesTable.update({ (UserDevicesTable.userId eq userId) and (UserDevicesTable.active eq true) }) {
            it[active] = false
            it[updatedAt] = Instant.now()
        }
    }
}
