package com.upchiapas.komonbe.config

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.ErrorResponseDto
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.response.respond
import java.time.Instant

/**
 * Configures HMAC-SHA256 JWT Bearer authentication with standardized Spanish error challenges.
 */
fun Application.configureSecurity(appConfig: AppConfig) {
    install(Authentication) {
        jwt("auth-jwt") {
            realm = appConfig.jwtRealm
            verifier(
                JWT.require(Algorithm.HMAC256(appConfig.jwtSecret))
                    .withAudience(appConfig.jwtAudience)
                    .withIssuer(appConfig.jwtIssuer)
                    .build(),
            )
            validate { credential ->
                val userIdClaim = credential.payload.getClaim("userId").asInt()
                if (userIdClaim != null && credential.payload.audience.contains(appConfig.jwtAudience)) {
                    JWTPrincipal(credential.payload)
                } else {
                    null
                }
            }
            challenge { _, _ ->
                call.respond(
                    HttpStatusCode.Unauthorized,
                    ErrorResponseDto(
                        code = "UNAUTHORIZED",
                        message = "Tu sesión expiró o el token Bearer es inválido.",
                        timestamp = Instant.now().toString(),
                    ),
                )
            }
        }
    }
}
