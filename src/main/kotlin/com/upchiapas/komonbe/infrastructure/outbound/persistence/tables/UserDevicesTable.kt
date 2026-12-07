package com.upchiapas.komonbe.infrastructure.outbound.persistence.tables

import org.jetbrains.exposed.dao.id.IntIdTable
import org.jetbrains.exposed.sql.ReferenceOption
import org.jetbrains.exposed.sql.javatime.CurrentTimestamp
import org.jetbrains.exposed.sql.javatime.timestamp

/**
 * Exposed table mapping the PostgreSQL `user_devices` table for push device lifecycle tracking.
 */
object UserDevicesTable : IntIdTable("user_devices") {
    val userId = reference("user_id", UsersTable, onDelete = ReferenceOption.CASCADE)
    val deviceToken = text("device_token")
    val platform = varchar("platform", 30)
    val deviceName = varchar("device_name", 120)
    val active = bool("active").default(true)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}
