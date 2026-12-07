package com.upchiapas.komonbe.domain.model

import java.time.Instant

enum class ContactCategory {
    SOPORTE,
    SUGERENCIA,
    REPORTE,
}

/**
 * Represents a support or feedback message submitted from the Contáctame screen.
 */
data class ContactMessage(
    val id: Int = 0,
    val userId: Int? = null,
    val name: String,
    val email: String,
    val subject: String,
    val message: String,
    val category: ContactCategory = ContactCategory.SOPORTE,
    val createdAt: Instant = Instant.now(),
)

/**
 * Represents a push notification device registration bound to an authenticated user account.
 */
data class DeviceRegistration(
    val id: Int = 0,
    val userId: Int,
    val deviceToken: String,
    val platform: String = "ANDROID",
    val deviceName: String = "Android Device",
    val active: Boolean = true,
    val updatedAt: Instant = Instant.now(),
)
