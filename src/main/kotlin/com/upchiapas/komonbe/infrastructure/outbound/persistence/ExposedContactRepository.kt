package com.upchiapas.komonbe.infrastructure.outbound.persistence

import com.upchiapas.komonbe.config.DatabaseFactory.dbQuery
import com.upchiapas.komonbe.domain.model.ContactMessage
import com.upchiapas.komonbe.domain.port.ContactRepositoryPort
import com.upchiapas.komonbe.infrastructure.outbound.persistence.tables.ContactMessagesTable
import org.jetbrains.exposed.dao.id.EntityID
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.insertAndGetId
import org.jetbrains.exposed.sql.selectAll
import com.upchiapas.komonbe.infrastructure.outbound.persistence.tables.UsersTable

/**
 * Exposed PostgreSQL implementation of ContactRepositoryPort.
 */
class ExposedContactRepository : ContactRepositoryPort {
    override suspend fun save(message: ContactMessage): ContactMessage = dbQuery {
        val insertedId = ContactMessagesTable.insertAndGetId {
            it[userId] = message.userId?.let { id -> EntityID(id, UsersTable) }
            it[name] = message.name
            it[email] = message.email
            it[subject] = message.subject
            it[ContactMessagesTable.message] = message.message
            it[category] = message.category
        }.value
        message.copy(id = insertedId)
    }

    override suspend fun findByUserId(userId: Int): List<ContactMessage> = dbQuery {
        ContactMessagesTable.selectAll()
            .where { ContactMessagesTable.userId eq userId }
            .orderBy(ContactMessagesTable.id, SortOrder.DESC)
            .map { it.toDomain() }
    }

    private fun ResultRow.toDomain(): ContactMessage = ContactMessage(
        id = this[ContactMessagesTable.id].value,
        userId = this[ContactMessagesTable.userId]?.value,
        name = this[ContactMessagesTable.name],
        email = this[ContactMessagesTable.email],
        subject = this[ContactMessagesTable.subject],
        message = this[ContactMessagesTable.message],
        category = this[ContactMessagesTable.category],
        createdAt = this[ContactMessagesTable.createdAt],
    )
}
