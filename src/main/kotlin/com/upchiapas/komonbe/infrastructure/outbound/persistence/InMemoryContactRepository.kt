package com.upchiapas.komonbe.infrastructure.outbound.persistence

import com.upchiapas.komonbe.domain.model.ContactMessage
import com.upchiapas.komonbe.domain.port.ContactRepositoryPort
import kotlinx.coroutines.sync.withLock

/**
 * Thread-safe in-memory implementation of ContactRepositoryPort.
 */
class InMemoryContactRepository(
    private val store: InMemoryPersistenceStore,
) : ContactRepositoryPort {
    override suspend fun save(message: ContactMessage): ContactMessage = store.lock.withLock {
        val nextId = store.contactSeq.getAndIncrement()
        val saved = message.copy(id = nextId)
        store.contactMessages[nextId] = saved
        saved
    }

    override suspend fun findByUserId(userId: Int): List<ContactMessage> = store.lock.withLock {
        store.contactMessages.values
            .filter { it.userId == userId }
            .sortedByDescending { it.id }
    }
}
