package com.upchiapas.komonbe.infrastructure.outbound.persistence.tables

import com.upchiapas.komonbe.domain.model.ContactCategory
import org.jetbrains.exposed.dao.id.IntIdTable
import org.jetbrains.exposed.sql.ReferenceOption
import org.jetbrains.exposed.sql.javatime.CurrentTimestamp
import org.jetbrains.exposed.sql.javatime.timestamp

/**
 * Exposed table mapping the PostgreSQL `contact_messages` table.
 */
object ContactMessagesTable : IntIdTable("contact_messages") {
    val userId = reference("user_id", UsersTable, onDelete = ReferenceOption.SET_NULL).nullable()
    val name = varchar("name", 120)
    val email = varchar("email", 150)
    val subject = varchar("subject", 160)
    val message = text("message")
    val category = enumerationByName<ContactCategory>("category", 20)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}
