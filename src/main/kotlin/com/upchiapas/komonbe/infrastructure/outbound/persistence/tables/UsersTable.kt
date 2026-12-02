package com.upchiapas.komonbe.infrastructure.outbound.persistence.tables

import com.upchiapas.komonbe.domain.model.UserRole
import org.jetbrains.exposed.dao.id.IntIdTable
import org.jetbrains.exposed.sql.javatime.CurrentTimestamp
import org.jetbrains.exposed.sql.javatime.timestamp

/**
 * Exposed table mapping the PostgreSQL `users` table.
 */
object UsersTable : IntIdTable("users") {
    val fullName = varchar("full_name", 120)
    val email = varchar("email", 150).uniqueIndex()
    val passwordHash = text("password_hash")
    val role = enumerationByName<UserRole>("role", 20)
    val fcmToken = text("fcm_token").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}
