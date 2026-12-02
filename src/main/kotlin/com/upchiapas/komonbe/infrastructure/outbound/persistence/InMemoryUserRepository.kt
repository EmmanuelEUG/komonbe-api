package com.upchiapas.komonbe.infrastructure.outbound.persistence

import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.User
import com.upchiapas.komonbe.domain.model.UserStats
import com.upchiapas.komonbe.domain.model.Vehicle
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import kotlinx.coroutines.sync.withLock

/**
 * Thread-safe in-memory implementation of UserRepositoryPort for zero-Docker local execution.
 */
class InMemoryUserRepository(
    private val store: InMemoryPersistenceStore,
) : UserRepositoryPort {

    override suspend fun findById(id: Int): User? = store.lock.withLock {
        store.users[id]?.let { user ->
            user.copy(vehicle = store.vehiclesByDriver[user.id])
        }
    }

    override suspend fun findByEmail(email: String): User? = store.lock.withLock {
        val normalized = email.trim().lowercase()
        store.users.values.firstOrNull { it.email == normalized }?.let { user ->
            user.copy(vehicle = store.vehiclesByDriver[user.id])
        }
    }

    override suspend fun saveNewUser(user: User, vehicle: Vehicle?): User = store.lock.withLock {
        val newUserId = store.userSeq.getAndIncrement()
        val savedVehicle = vehicle?.let {
            val vehicleId = store.vehicleSeq.getAndIncrement()
            val v = it.copy(id = vehicleId, driverId = newUserId)
            store.vehiclesByDriver[newUserId] = v
            v
        }
        val savedUser = user.copy(
            id = newUserId,
            email = user.email.trim().lowercase(),
            vehicle = savedVehicle,
        )
        store.users[newUserId] = savedUser
        savedUser
    }

    override suspend fun upsertVehicle(driverId: Int, vehicle: Vehicle): Vehicle = store.lock.withLock {
        val existingId = store.vehiclesByDriver[driverId]?.id ?: store.vehicleSeq.getAndIncrement()
        val saved = vehicle.copy(id = existingId, driverId = driverId)
        store.vehiclesByDriver[driverId] = saved
        store.users[driverId]?.let { currentUser ->
            store.users[driverId] = currentUser.copy(vehicle = saved)
        }
        saved
    }

    override suspend fun updateFcmToken(userId: Int, fcmToken: String?) {
        store.lock.withLock {
            store.users[userId]?.let { user ->
                store.users[userId] = user.copy(fcmToken = fcmToken)
            }
        }
    }

    override suspend fun getUserStats(userId: Int): UserStats = store.lock.withLock {
        val driverTrips = store.routes.values.count {
            it.driverId == userId && it.status != RouteStatus.CANCELLED
        }
        val passengerTrips = store.bookings.values.count {
            it.passengerId == userId && it.status != BookingStatus.CANCELLED
        }
        UserStats(
            totalTripsAsDriver = driverTrips,
            totalTripsAsPassenger = passengerTrips,
        )
    }
}
