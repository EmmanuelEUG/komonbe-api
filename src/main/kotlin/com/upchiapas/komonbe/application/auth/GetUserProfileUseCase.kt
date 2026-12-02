package com.upchiapas.komonbe.application.auth

import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.model.User
import com.upchiapas.komonbe.domain.model.UserStats
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Loads the authenticated user's account profile, registered vehicle, and trip statistics.
 */
class GetUserProfileUseCase(
    private val userRepo: UserRepositoryPort,
) {
    suspend operator fun invoke(userId: Int): Pair<User, UserStats> {
        val user = userRepo.findById(userId)
            ?: throw NotFoundException("Usuario no encontrado", code = "USER_NOT_FOUND")
        val stats = userRepo.getUserStats(userId)
        return user to stats
    }
}
