package com.upchiapas.komonbe.domain.port

import com.upchiapas.komonbe.domain.model.User

/**
 * Outbound security port for generating signed authentication tokens.
 */
interface TokenProviderPort {
    val expiresInSeconds: Long
    fun generateToken(user: User): String
}
