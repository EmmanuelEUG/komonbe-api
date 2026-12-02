package com.upchiapas.komonbe.domain.port

import com.upchiapas.komonbe.domain.model.User
import com.upchiapas.komonbe.domain.model.UserStats
import com.upchiapas.komonbe.domain.model.Vehicle

/**
 * Outbound persistence port for user accounts, vehicles, FCM tokens, and trip stats.
 */
interface UserRepositoryPort {
    suspend fun findById(id: Int): User?
    suspend fun findByEmail(email: String): User?
    suspend fun saveNewUser(user: User, vehicle: Vehicle?): User
    suspend fun upsertVehicle(driverId: Int, vehicle: Vehicle): Vehicle
    suspend fun updateFcmToken(userId: Int, fcmToken: String?)
    suspend fun getUserStats(userId: Int): UserStats
}
