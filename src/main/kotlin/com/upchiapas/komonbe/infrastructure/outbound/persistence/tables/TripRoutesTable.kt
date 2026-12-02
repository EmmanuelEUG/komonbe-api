package com.upchiapas.komonbe.infrastructure.outbound.persistence.tables

import com.upchiapas.komonbe.domain.model.RouteStatus
import org.jetbrains.exposed.dao.id.IntIdTable
import org.jetbrains.exposed.sql.javatime.CurrentTimestamp
import org.jetbrains.exposed.sql.javatime.timestamp

/**
 * Exposed metadata definition for PostgreSQL `trip_routes`; geometry operations use PostGIS SQL.
 */
object TripRoutesTable : IntIdTable("trip_routes") {
    val driverId = reference("driver_id", UsersTable)
    val originName = varchar("origin_name", 180)
    val destinationName = varchar("destination_name", 180)
    val encodedPolyline = text("encoded_polyline")
    val distanceMeters = integer("distance_meters")
    val durationSeconds = integer("duration_seconds")
    val departureTime = timestamp("departure_time")
    val totalSeatsOffered = integer("total_seats_offered")
    val availableSeats = integer("available_seats")
    val driverContribution = decimal("driver_contribution", 10, 2)
    val serviceFee = decimal("service_fee", 10, 2)
    val totalSeatPrice = decimal("total_seat_price", 10, 2)
    val status = enumerationByName<RouteStatus>("status", 20)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}
