package com.upchiapas.komonbe.infrastructure.inbound.http.routes

import com.upchiapas.komonbe.domain.exception.AuthenticationException
import com.upchiapas.komonbe.domain.exception.ValidationException
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal

/**
 * Extracts the authenticated user ID from the verified JWT principal.
 */
fun ApplicationCall.userId(): Int {
    val principal = principal<JWTPrincipal>()
        ?: throw AuthenticationException("Token JWT requerido o inválido")
    return principal.payload.getClaim("userId").asInt()
        ?: throw AuthenticationException("El token JWT no contiene identificador de usuario")
}

/**
 * Extracts a positive integer path parameter or throws ValidationException.
 */
fun ApplicationCall.requireIntPathParam(name: String): Int {
    val raw = parameters[name]
        ?: throw ValidationException("Parámetro de ruta '$name' requerido")
    return raw.toIntOrNull()?.takeIf { it > 0 }
        ?: throw ValidationException("Parámetro '$name' debe ser un entero positivo")
}

/**
 * Extracts a required Double query parameter or throws ValidationException.
 */
fun ApplicationCall.requireDoubleQuery(name: String): Double {
    val raw = request.queryParameters[name]
        ?: throw ValidationException("Parámetro de consulta '$name' es obligatorio")
    return raw.toDoubleOrNull()
        ?: throw ValidationException("Parámetro '$name' debe ser un número decimal válido")
}

/**
 * Extracts a required non-blank String query parameter or throws ValidationException.
 */
fun ApplicationCall.requireStringQuery(name: String): String {
    return request.queryParameters[name]?.takeIf { it.isNotBlank() }
        ?: throw ValidationException("Parámetro de consulta '$name' es obligatorio")
}
