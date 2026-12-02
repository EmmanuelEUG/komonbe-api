package com.upchiapas.komonbe.application.auth

import com.upchiapas.komonbe.domain.exception.AuthenticationException
import com.upchiapas.komonbe.domain.exception.ConflictException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.User
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.PasswordHasherPort
import com.upchiapas.komonbe.domain.port.TokenProviderPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class RegisterAndLoginUseCaseTest {
    private val userRepo = mockk<UserRepositoryPort>()
    private val passwordHasher = mockk<PasswordHasherPort>()
    private val tokenProvider = mockk<TokenProviderPort>()

    private val registerUseCase = RegisterUserUseCase(userRepo, passwordHasher, tokenProvider)
    private val loginUseCase = LoginUserUseCase(userRepo, passwordHasher, tokenProvider)

    @Test
    fun `should register passenger with any valid global gmail email when data is valid`() = runBlocking {
        coEvery { userRepo.findByEmail("ana.lopez@gmail.com") } returns null
        every { passwordHasher.hash("Password123!") } returns "hashed_pw"
        val savedUser = User(
            id = 7,
            fullName = "Ana López",
            email = "ana.lopez@gmail.com",
            passwordHash = "hashed_pw",
            role = UserRole.PASSENGER,
        )
        coEvery { userRepo.saveNewUser(any(), null) } returns savedUser
        every { tokenProvider.generateToken(savedUser) } returns "jwt-token"
        every { tokenProvider.expiresInSeconds } returns 86400L

        val result = registerUseCase(
            RegisterCommand(
                fullName = "Ana López",
                email = "Ana.Lopez@gmail.com",
                password = "Password123!",
                role = UserRole.PASSENGER,
                vehicle = null,
            ),
        )

        assertEquals("jwt-token", result.accessToken)
        assertEquals("ana.lopez@gmail.com", result.user.email)
    }

    @Test
    fun `should throw ValidationException when driver omits mandatory vehicle`() = runBlocking {
        assertThrows<ValidationException> {
            registerUseCase(
                RegisterCommand(
                    fullName = "Luis Conductor",
                    email = "luis@yahoo.com",
                    password = "Password123!",
                    role = UserRole.DRIVER,
                    vehicle = null,
                ),
            )
        }
        Unit
    }

    @Test
    fun `should throw ConflictException when email already exists`() = runBlocking {
        coEvery { userRepo.findByEmail("emmanuel@gmail.com") } returns User(
            id = 1,
            fullName = "Emmanuel",
            email = "emmanuel@gmail.com",
            passwordHash = "h",
            role = UserRole.PASSENGER,
        )

        assertThrows<ConflictException> {
            registerUseCase(
                RegisterCommand(
                    fullName = "Emmanuel",
                    email = "emmanuel@gmail.com",
                    password = "Password123!",
                    role = UserRole.PASSENGER,
                ),
            )
        }
        Unit
    }

    @Test
    fun `should throw AuthenticationException when login password does not match`() = runBlocking {
        coEvery { userRepo.findByEmail("emmanuel@gmail.com") } returns User(
            id = 1,
            fullName = "Emmanuel",
            email = "emmanuel@gmail.com",
            passwordHash = "hash",
            role = UserRole.PASSENGER,
        )
        every { passwordHasher.verify("wrong_pass", "hash") } returns false

        assertThrows<AuthenticationException> {
            loginUseCase("emmanuel@gmail.com", "wrong_pass")
        }
        Unit
    }
}
