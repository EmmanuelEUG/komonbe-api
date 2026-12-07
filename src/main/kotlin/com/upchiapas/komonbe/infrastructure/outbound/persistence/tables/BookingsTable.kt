package com.upchiapas.komonbe.infrastructure.outbound.persistence.tables

import com.upchiapas.komonbe.domain.model.BookingStatus
import org.jetbrains.exposed.dao.id.IntIdTable
import org.jetbrains.exposed.sql.javatime.CurrentTimestamp
import org.jetbrains.exposed.sql.javatime.timestamp

/**
 * Exposed metadata definition for PostgreSQL `bookings`; point geometries use PostGIS SQL.
 */
object BookingsTable : IntIdTable("bookings") {
    val routeId = reference("route_id", TripRoutesTable)
    val passengerId = reference("passenger_id", UsersTable)
    val pickupLabel = varchar("pickup_label", 180).nullable()
    val dropoffLabel = varchar("dropoff_label", 180).nullable()
    val subDistanceMeters = integer("sub_distance_meters")
    val driverContribution = decimal("driver_contribution", 10, 2)
    val serviceFee = decimal("service_fee", 10, 2)
    val codiReference = varchar("codi_reference", 64).nullable()
    val codiQrPayload = text("codi_qr_payload").nullable()
    val refundReference = varchar("refund_reference", 64).nullable()
    val refundQrPayload = text("refund_qr_payload").nullable()
    val providerTxId = varchar("provider_tx_id", 120).nullable()
    val amount = decimal("amount", 10, 2)
    val status = enumerationByName<BookingStatus>("status", 25)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val paidAt = timestamp("paid_at").nullable()
    val refundedAt = timestamp("refunded_at").nullable()
}
