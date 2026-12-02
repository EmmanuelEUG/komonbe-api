package com.upchiapas.komonbe.application.auth

import com.upchiapas.komonbe.domain.exception.AuthenticationException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.port.PasswordHasherPort
import com.upchiapas.komonbe.domain.port.TokenProviderPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Authenticates existing user credentials against BCrypt hash and issues a JWT session token.
 */
class LoginUserUseCase(
    private val userRepo: UserRepositoryPort,
    private val passwordHasher: PasswordHasherPort,
    private val tokenProvider: TokenProviderPort,
) {
    suspend operator fun invoke(email: String, password: String): AuthResult {
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isBlank() || password.isBlank()) {
            throw ValidationException("Debes ingresar tu correo y contraseña", code = "EMPTY_CREDENTIALS")
        }

        val user = userRepo.findByEmail(cleanEmail)
            ?: throw AuthenticationException("Correo o contraseña incorrectos", code = "INVALID_CREDENTIALS")

        if (!passwordHasher.verify(password, user.passwordHash)) {
            throw AuthenticationException("Correo o contraseña incorrectos", code = "INVALID_CREDENTIALS")
        }

        val token = tokenProvider.generateToken(user)
        return AuthResult(
            accessToken = token,
            expiresInSeconds = tokenProvider.expiresInSeconds,
            user = user,
        )
    }
}
