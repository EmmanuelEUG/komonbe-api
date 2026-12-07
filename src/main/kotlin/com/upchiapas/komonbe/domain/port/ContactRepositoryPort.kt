package com.upchiapas.komonbe.domain.port

import com.upchiapas.komonbe.domain.model.ContactMessage

/**
 * Outbound persistence port for user support / contact messages.
 */
interface ContactRepositoryPort {
    suspend fun save(message: ContactMessage): ContactMessage
    suspend fun findByUserId(userId: Int): List<ContactMessage>
}
