package com.upchiapas.komonbe.infrastructure.outbound.security

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.upchiapas.komonbe.domain.model.User
import com.upchiapas.komonbe.domain.port.TokenProviderPort
import java.util.Date

/**
 * HMAC-SHA256 JWT token issuer with 24-hour expiration aligned with SecurityConfig verification.
 */
class JwtTokenProvider(
    private val secret: String,
    private val issuer: String,
    private val audience: String,
    private val expiresInMs: Long,
) : TokenProviderPort {
    override val expiresInSeconds: Long = expiresInMs / 1000L

    override fun generateToken(user: User): String {
        val now = System.currentTimeMillis()
        return JWT.create()
            .withAudience(audience)
            .withIssuer(issuer)
            .withSubject(user.email)
            .withClaim("userId", user.id)
            .withClaim("role", user.role.name)
            .withClaim("email", user.email)
            .withIssuedAt(Date(now))
            .withExpiresAt(Date(now + expiresInMs))
            .sign(Algorithm.HMAC256(secret))
    }
}
