package com.upchiapas.komonbe.application.contact

import com.upchiapas.komonbe.domain.model.ContactMessage
import com.upchiapas.komonbe.domain.port.ContactRepositoryPort

/**
 * Lists support/contact messages previously submitted by the authenticated user.
 */
class GetMyContactMessagesUseCase(
    private val contactRepo: ContactRepositoryPort,
) {
    suspend operator fun invoke(userId: Int): List<ContactMessage> = contactRepo.findByUserId(userId)
}
