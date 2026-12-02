package com.upchiapas.komonbe.infrastructure.outbound.persistence

import com.upchiapas.komonbe.config.DatabaseFactory.dbQuery
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.model.User
import com.upchiapas.komonbe.domain.model.UserStats
import com.upchiapas.komonbe.domain.model.Vehicle
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import com.upchiapas.komonbe.infrastructure.outbound.persistence.tables.BookingsTable
import com.upchiapas.komonbe.infrastructure.outbound.persistence.tables.TripRoutesTable
import com.upchiapas.komonbe.infrastructure.outbound.persistence.tables.UsersTable
import com.upchiapas.komonbe.infrastructure.outbound.persistence.tables.VehiclesTable
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insertAndGetId
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update

/**
 * Exposed PostgreSQL implementation of UserRepositoryPort.
 */
class ExposedUserRepository : UserRepositoryPort {

    override suspend fun findById(id: Int): User? = dbQuery {
        val userRow = UsersTable.selectAll()
            .where { UsersTable.id eq id }
            .singleOrNull() ?: return@dbQuery null
        val vehicleRow = VehiclesTable.selectAll()
            .where { VehiclesTable.driverId eq id }
            .singleOrNull()
        userRow.toDomain(vehicleRow?.toDomain())
    }

    override suspend fun findByEmail(email: String): User? = dbQuery {
        val normalized = email.trim().lowercase()
        val userRow = UsersTable.selectAll()
            .where { UsersTable.email eq normalized }
            .singleOrNull() ?: return@dbQuery null
        val userId = userRow[UsersTable.id].value
        val vehicleRow = VehiclesTable.selectAll()
            .where { VehiclesTable.driverId eq userId }
            .singleOrNull()
        userRow.toDomain(vehicleRow?.toDomain())
    }

    override suspend fun saveNewUser(user: User, vehicle: Vehicle?): User = dbQuery {
        val normalizedEmail = user.email.trim().lowercase()
        val userId = UsersTable.insertAndGetId {
            it[fullName] = user.fullName
            it[email] = normalizedEmail
            it[passwordHash] = user.passwordHash
            it[role] = user.role
            it[fcmToken] = user.fcmToken
        }.value

        val savedVehicle = vehicle?.let { v ->
            val vehicleId = VehiclesTable.insertAndGetId {
                it[driverId] = userId
                it[brand] = v.brand
                it[model] = v.model
                it[plates] = v.plates
                it[passengerCapacity] = v.passengerCapacity
            }.value
            v.copy(id = vehicleId, driverId = userId)
        }

        user.copy(
            id = userId,
            email = normalizedEmail,
            vehicle = savedVehicle,
        )
    }

    override suspend fun upsertVehicle(driverId: Int, vehicle: Vehicle): Vehicle = dbQuery {
        val existing = VehiclesTable.selectAll()
            .where { VehiclesTable.driverId eq driverId }
            .singleOrNull()

        if (existing == null) {
            val vehicleId = VehiclesTable.insertAndGetId {
                it[VehiclesTable.driverId] = driverId
                it[brand] = vehicle.brand
                it[model] = vehicle.model
                it[plates] = vehicle.plates
                it[passengerCapacity] = vehicle.passengerCapacity
            }.value
            vehicle.copy(id = vehicleId, driverId = driverId)
        } else {
            VehiclesTable.update({ VehiclesTable.driverId eq driverId }) {
                it[brand] = vehicle.brand
                it[model] = vehicle.model
                it[plates] = vehicle.plates
                it[passengerCapacity] = vehicle.passengerCapacity
            }
            vehicle.copy(id = existing[VehiclesTable.id].value, driverId = driverId)
        }
    }

    override suspend fun updateFcmToken(userId: Int, fcmToken: String?) {
        dbQuery {
            UsersTable.update({ UsersTable.id eq userId }) {
                it[UsersTable.fcmToken] = fcmToken
            }
        }
    }

    override suspend fun getUserStats(userId: Int): UserStats = dbQuery {
        val driverCount = TripRoutesTable.selectAll()
            .where {
                (TripRoutesTable.driverId eq userId) and
                    (TripRoutesTable.status neq RouteStatus.CANCELLED)
            }
            .count()
            .toInt()

        val passengerCount = BookingsTable.selectAll()
            .where {
                (BookingsTable.passengerId eq userId) and
                    (BookingsTable.status neq BookingStatus.CANCELLED)
            }
            .count()
            .toInt()

        UserStats(
            totalTripsAsDriver = driverCount,
            totalTripsAsPassenger = passengerCount,
        )
    }

    private fun ResultRow.toDomain(vehicle: Vehicle?): User = User(
        id = this[UsersTable.id].value,
        fullName = this[UsersTable.fullName],
        email = this[UsersTable.email],
        passwordHash = this[UsersTable.passwordHash],
        role = this[UsersTable.role],
        fcmToken = this[UsersTable.fcmToken],
        vehicle = vehicle,
        createdAt = this[UsersTable.createdAt],
    )

    private fun ResultRow.toDomain(): Vehicle = Vehicle(
        id = this[VehiclesTable.id].value,
        driverId = this[VehiclesTable.driverId].value,
        brand = this[VehiclesTable.brand],
        model = this[VehiclesTable.model],
        plates = this[VehiclesTable.plates],
        passengerCapacity = this[VehiclesTable.passengerCapacity],
    )
}
