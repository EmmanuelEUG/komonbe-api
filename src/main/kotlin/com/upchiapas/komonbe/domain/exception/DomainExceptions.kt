package com.upchiapas.komonbe.domain.exception

/**
 * Base sealed exception for all domain and business-rule failures.
 */
sealed class KomonBeException(
    val code: String,
    override val message: String,
    val fieldErrors: Map<String, String> = emptyMap(),
) : RuntimeException(message)

/** Thrown when input validation or a temporal/value rule fails (HTTP 400). */
class ValidationException(
    message: String,
    code: String = "VALIDATION_ERROR",
    fieldErrors: Map<String, String> = emptyMap(),
) : KomonBeException(code, message, fieldErrors)

/** Thrown when credentials or JWT token are invalid or missing (HTTP 401). */
class AuthenticationException(
    message: String = "No autorizado",
    code: String = "UNAUTHORIZED",
) : KomonBeException(code, message)

/** Thrown when the authenticated user lacks role or resource ownership (HTTP 403). */
class AuthorizationException(
    message: String = "No tienes permisos para realizar esta acción",
    code: String = "FORBIDDEN",
) : KomonBeException(code, message)

/** Thrown when the requested domain entity does not exist (HTTP 404). */
class NotFoundException(
    message: String = "Recurso no encontrado",
    code: String = "NOT_FOUND",
) : KomonBeException(code, message)

/** Thrown on duplicate email, duplicate active booking, or zero remaining seats (HTTP 409). */
class ConflictException(
    message: String,
    code: String = "CONFLICT",
) : KomonBeException(code, message)

/** Thrown when an external upstream provider (Google Routes or api.pey) fails (HTTP 502). */
class ExternalGatewayException(
    message: String = "Error de comunicación con servicio externo",
    code: String = "EXTERNAL_GATEWAY_ERROR",
) : KomonBeException(code, message)
