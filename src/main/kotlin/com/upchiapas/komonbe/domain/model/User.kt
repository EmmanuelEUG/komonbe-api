package com.upchiapas.komonbe.domain.model

import java.time.Instant

/**
 * Primary role chosen by a user upon registration.
 */
enum class UserRole {
    DRIVER,
    PASSENGER,
}

/**
 * Registered vehicle details required for users with the DRIVER role.
 */
data class Vehicle(
    val id: Int = 0,
    val driverId: Int = 0,
    val brand: String,
    val model: String,
    val plates: String,
    val passengerCapacity: Int,
) {
    /** Formatted human-readable label shared in route listings. */
    fun displayLabel(): String = "$brand $model • $plates"
}

/**
 * Core user entity stored globally without institutional domain restrictions.
 */
data class User(
    val id: Int = 0,
    val fullName: String,
    val email: String,
    val passwordHash: String,
    val role: UserRole,
    val fcmToken: String? = null,
    val vehicle: Vehicle? = null,
    val createdAt: Instant = Instant.now(),
)

/**
 * Aggregated user trip counts displayed in the account profile view.
 */
data class UserStats(
    val totalTripsAsDriver: Int,
    val totalTripsAsPassenger: Int,
)
