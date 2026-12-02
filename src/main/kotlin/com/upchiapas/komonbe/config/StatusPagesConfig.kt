package com.upchiapas.komonbe.config

import com.upchiapas.komonbe.domain.exception.AuthenticationException
import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.ConflictException
import com.upchiapas.komonbe.domain.exception.ExternalGatewayException
import com.upchiapas.komonbe.domain.exception.KomonBeException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.ErrorResponseDto
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import java.time.Instant

/**
 * Translates domain and framework exceptions uniformly into ErrorResponseDto HTTP responses.
 */
fun Application.configureStatusPages() {
    install(StatusPages) {
        exception<KomonBeException> { call, cause ->
            val status = when (cause) {
                is ValidationException -> HttpStatusCode.BadRequest
                is AuthenticationException -> HttpStatusCode.Unauthorized
                is AuthorizationException -> HttpStatusCode.Forbidden
                is NotFoundException -> HttpStatusCode.NotFound
                is ConflictException -> HttpStatusCode.Conflict
                is ExternalGatewayException -> HttpStatusCode.BadGateway
            }
            call.respond(
                status,
                ErrorResponseDto(
                    code = cause.code,
                    message = cause.message,
                    timestamp = Instant.now().toString(),
                    fieldErrors = cause.fieldErrors,
                ),
            )
        }

        exception<BadRequestException> { call, cause ->
            call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponseDto(
                    code = "MALFORMED_REQUEST",
                    message = "El cuerpo JSON de la petición es inválido o incompleto.",
                    timestamp = Instant.now().toString(),
                ),
            )
            call.application.log.debug("Malformed JSON request: {}", cause.message)
        }

        exception<Throwable> { call, cause ->
            call.application.log.error("Unhandled backend exception", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ErrorResponseDto(
                    code = "INTERNAL_SERVER_ERROR",
                    message = "Ocurrió un error interno en el servidor de KomonBe.",
                    timestamp = Instant.now().toString(),
                ),
            )
        }
    }
}
