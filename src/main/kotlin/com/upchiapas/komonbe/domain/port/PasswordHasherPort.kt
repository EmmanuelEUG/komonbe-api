package com.upchiapas.komonbe.domain.port

/**
 * Outbound security port for password hashing and verification.
 */
interface PasswordHasherPort {
    fun hash(rawPassword: String): String
    fun verify(rawPassword: String, passwordHash: String): Boolean
}
