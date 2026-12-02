package com.upchiapas.komonbe.infrastructure.outbound.persistence.tables

import org.jetbrains.exposed.dao.id.IntIdTable
import org.jetbrains.exposed.sql.ReferenceOption

/**
 * Exposed table mapping the PostgreSQL `vehicles` table.
 */
object VehiclesTable : IntIdTable("vehicles") {
    val driverId = reference("driver_id", UsersTable, onDelete = ReferenceOption.CASCADE).uniqueIndex()
    val brand = varchar("brand", 60)
    val model = varchar("model", 60)
    val plates = varchar("plates", 20)
    val passengerCapacity = integer("passenger_capacity")
}
