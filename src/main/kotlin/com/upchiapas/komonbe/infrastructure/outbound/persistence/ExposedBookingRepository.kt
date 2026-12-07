package com.upchiapas.komonbe.infrastructure.outbound.persistence

import com.upchiapas.komonbe.config.DatabaseFactory
import com.upchiapas.komonbe.config.DatabaseFactory.dbQuery
import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.ConflictException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.service.FareProrationService
import java.math.BigDecimal
import java.sql.Connection
import java.sql.ResultSet
import java.sql.Timestamp
import java.sql.Types
import java.time.Instant
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Exposed + PostgreSQL/PostGIS repository implementing pessimistic SELECT ... FOR UPDATE transactions.
 */
class ExposedBookingRepository : BookingRepositoryPort {

    override suspend fun createAtomicBooking(
        routeId: Int,
        passengerId: Int,
        pickup: GeoPoint,
        dropoff: GeoPoint,
        pickupLabel: String,
        dropoffLabel: String,
    ): Booking = dbQuery {
        val conn = DatabaseFactory.currentJdbcConnection()

        // 1. Lock target route row for atomic seat check & decrement
        val lockSql = """
            SELECT r.id, r.driver_id, r.available_seats, r.status, r.duration_seconds, r.departure_time,
                   v.passenger_capacity
            FROM trip_routes r
            JOIN vehicles v ON v.driver_id = r.driver_id
            WHERE r.id = ?
            FOR UPDATE OF r
        """.trimIndent()

        var driverId = 0
        var availableSeats = 0
        var routeStatus = RouteStatus.ACTIVE
        var durationSeconds = 0
        var departureTime = Instant.now()
        var vehicleCapacity = 4

        conn.prepareStatement(lockSql).use { stmt ->
            stmt.setInt(1, routeId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) {
                    throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")
                }
                driverId = rs.getInt("driver_id")
                availableSeats = rs.getInt("available_seats")
                routeStatus = RouteStatus.valueOf(rs.getString("status"))
                durationSeconds = rs.getInt("duration_seconds")
                departureTime = rs.getTimestamp("departure_time").toInstant()
                vehicleCapacity = rs.getInt("passenger_capacity")
            }
        }

        if (routeStatus != RouteStatus.ACTIVE || availableSeats < 1) {
            throw ConflictException(
                message = "Lo sentimos, no hay asientos disponibles en esta ruta.",
                code = "NO_SEATS_AVAILABLE",
            )
        }

        // 2. Ensure passenger has no existing active reservation on this route
        val dupSql = """
            SELECT COUNT(*) FROM bookings
            WHERE route_id = ? AND passenger_id = ?
              AND status IN ('RESERVED', 'PENDING_PAYMENT', 'PAID', 'REFUND_PENDING')
        """.trimIndent()
        conn.prepareStatement(dupSql).use { stmt ->
            stmt.setInt(1, routeId)
            stmt.setInt(2, passengerId)
            stmt.executeQuery().use { rs ->
                if (rs.next() && rs.getInt(1) > 0) {
                    throw ConflictException(
                        message = "Ya tienes una reserva activa en esta ruta.",
                        code = "DUPLICATE_BOOKING",
                    )
                }
            }
        }

        // 3. Snap passenger sub-segment onto route_line in PostGIS and verify forward direction
        val geoSql = snapSubsegmentSql()

        var fracA = 0.0
        var fracB = 0.0
        var snappedPickup = pickup
        var snappedDropoff = dropoff
        conn.prepareStatement(geoSql).use { stmt ->
            stmt.setDouble(1, pickup.lng)
            stmt.setDouble(2, pickup.lat)
            stmt.setDouble(3, dropoff.lng)
            stmt.setDouble(4, dropoff.lat)
            stmt.setInt(5, routeId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) {
                    throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")
                }
                fracA = rs.getDouble("frac_a")
                fracB = rs.getDouble("frac_b")
                snappedPickup = GeoPoint(rs.getDouble("p_lat"), rs.getDouble("p_lng"))
                snappedDropoff = GeoPoint(rs.getDouble("d_lat"), rs.getDouble("d_lng"))
            }
        }

        if (fracA >= fracB) {
            throw ValidationException(
                message = "El punto de subida debe ubicarse antes que el punto de descenso en la ruta.",
                code = "INVALID_SUBSEGMENT",
            )
        }

        val subDistSql = """
            SELECT GREATEST(100, ROUND(ST_Length(ST_LineSubstring(route_line, CAST(? AS DOUBLE PRECISION), CAST(? AS DOUBLE PRECISION))::geography)::numeric)::INT) AS sub_m
            FROM trip_routes WHERE id = ?
        """.trimIndent()
        val subDistanceMeters = conn.prepareStatement(subDistSql).use { stmt ->
            stmt.setDouble(1, fracA)
            stmt.setDouble(2, fracB)
            stmt.setInt(3, routeId)
            stmt.executeQuery().use { rs ->
                rs.next()
                max(100, rs.getInt("sub_m"))
            }
        }

        val fare = FareProrationService.calculate(subDistanceMeters, vehicleCapacity)

        // 4. Insert booking as RESERVED (no prepayment) and atomically decrement seat inventory
        val insertSql = """
            INSERT INTO bookings (
                route_id, passenger_id, pickup_point, dropoff_point,
                pickup_label, dropoff_label, sub_distance_meters,
                driver_contribution, service_fee, amount, status
            ) VALUES (
                ?, ?, ST_SetSRID(ST_MakePoint(?, ?), 4326), ST_SetSRID(ST_MakePoint(?, ?), 4326),
                ?, ?, ?, ?, ?, ?, 'RESERVED'
            ) RETURNING id
        """.trimIndent()

        val bookingId = conn.prepareStatement(insertSql).use { stmt ->
            stmt.setInt(1, routeId)
            stmt.setInt(2, passengerId)
            stmt.setDouble(3, snappedPickup.lng)
            stmt.setDouble(4, snappedPickup.lat)
            stmt.setDouble(5, snappedDropoff.lng)
            stmt.setDouble(6, snappedDropoff.lat)
            stmt.setString(7, pickupLabel)
            stmt.setString(8, dropoffLabel)
            stmt.setInt(9, subDistanceMeters)
            stmt.setBigDecimal(10, BigDecimal.valueOf(fare.driverContribution))
            stmt.setBigDecimal(11, BigDecimal.valueOf(fare.serviceFee))
            stmt.setBigDecimal(12, BigDecimal.valueOf(fare.totalAmount))
            stmt.executeQuery().use { rs ->
                rs.next()
                rs.getInt("id")
            }
        }

        val newSeats = availableSeats - 1
        val nextRouteStatus = if (newSeats == 0) RouteStatus.FULL else routeStatus
        conn.prepareStatement("UPDATE trip_routes SET available_seats = ?, status = ? WHERE id = ?").use { stmt ->
            stmt.setInt(1, newSeats)
            stmt.setString(2, nextRouteStatus.name)
            stmt.setInt(3, routeId)
            stmt.executeUpdate()
        }

        val estPickup = departureTime.plusSeconds((fracA * durationSeconds).roundToLong())
        val estDropoff = departureTime.plusSeconds((fracB * durationSeconds).roundToLong())
        fetchBookingByIdInternal(conn, bookingId) ?: Booking(
            id = bookingId,
            routeId = routeId,
            passengerId = passengerId,
            passengerName = "",
            driverId = driverId,
            driverName = "",
            vehicleLabel = "",
            pickupPoint = snappedPickup,
            dropoffPoint = snappedDropoff,
            pickupLabel = pickupLabel,
            dropoffLabel = dropoffLabel,
            subDistanceMeters = subDistanceMeters,
            driverContribution = fare.driverContribution,
            serviceFee = fare.serviceFee,
            amount = fare.totalAmount,
            status = BookingStatus.RESERVED,
            estimatedPickupTime = estPickup,
            estimatedDropoffTime = estDropoff,
        )
    }

    override suspend fun findById(bookingId: Int): Booking? = dbQuery {
        fetchBookingByIdInternal(DatabaseFactory.currentJdbcConnection(), bookingId)
    }

    override suspend fun findByCodiReference(codiReference: String): Booking? = dbQuery {
        val sql = baseBookingSelect() + " WHERE b.codi_reference = ?"
        val conn = DatabaseFactory.currentJdbcConnection()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, codiReference)
            stmt.executeQuery().use { rs ->
                if (rs.next()) rs.toBooking() else null
            }
        }
    }

    override suspend fun findByRefundReference(refundReference: String): Booking? = dbQuery {
        val sql = baseBookingSelect() + " WHERE b.refund_reference = ?"
        val conn = DatabaseFactory.currentJdbcConnection()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, refundReference)
            stmt.executeQuery().use { rs ->
                if (rs.next()) rs.toBooking() else null
            }
        }
    }

    override suspend fun findByPassengerId(passengerId: Int): List<Booking> = dbQuery {
        val sql = baseBookingSelect() + " WHERE b.passenger_id = ? ORDER BY b.created_at DESC"
        val conn = DatabaseFactory.currentJdbcConnection()
        val list = mutableListOf<Booking>()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setInt(1, passengerId)
            stmt.executeQuery().use { rs ->
                while (rs.next()) list.add(rs.toBooking())
            }
        }
        list
    }

    override suspend fun findActiveBookingsByRouteId(routeId: Int): List<Booking> = dbQuery {
        val sql = baseBookingSelect() + " WHERE b.route_id = ? AND b.status != 'CANCELLED'"
        val conn = DatabaseFactory.currentJdbcConnection()
        val list = mutableListOf<Booking>()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setInt(1, routeId)
            stmt.executeQuery().use { rs ->
                while (rs.next()) list.add(rs.toBooking())
            }
        }
        list
    }

    override suspend fun cancelAtomicBooking(bookingId: Int, passengerId: Int): Booking = dbQuery {
        val conn = DatabaseFactory.currentJdbcConnection()
        val existing = fetchBookingByIdInternal(conn, bookingId)
            ?: throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")

        if (existing.passengerId != passengerId) {
            throw AuthorizationException("Solo puedes cancelar tus propias reservas")
        }
        if (existing.status != BookingStatus.RESERVED) {
            throw ConflictException(
                message = "Solo se pueden cancelar reservas en estado RESERVED antes de iniciar el cobro CoDi",
                code = "CANNOT_CANCEL_BOOKING",
            )
        }

        conn.prepareStatement("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?").use { stmt ->
            stmt.setInt(1, bookingId)
            stmt.executeUpdate()
        }

        restoreRouteSeatInternal(conn, existing.routeId)

        fetchBookingByIdInternal(conn, bookingId) ?: existing.copy(status = BookingStatus.CANCELLED)
    }

    override suspend fun saveCodiOrder(bookingId: Int, codiReference: String, qrPayload: String): Booking = dbQuery {
        val conn = DatabaseFactory.currentJdbcConnection()
        val sql = """
            UPDATE bookings
            SET status = 'PENDING_PAYMENT', codi_reference = ?, codi_qr_payload = ?
            WHERE id = ?
        """.trimIndent()
        val rows = conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, codiReference)
            stmt.setString(2, qrPayload)
            stmt.setInt(3, bookingId)
            stmt.executeUpdate()
        }
        if (rows == 0) throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")
        fetchBookingByIdInternal(conn, bookingId)
            ?: throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")
    }

    override suspend fun saveRefundOrder(
        bookingId: Int,
        refundReference: String,
        refundQrPayload: String,
    ): Booking = dbQuery {
        val conn = DatabaseFactory.currentJdbcConnection()
        val sql = """
            UPDATE bookings
            SET status = 'REFUND_PENDING', refund_reference = ?, refund_qr_payload = ?
            WHERE id = ?
        """.trimIndent()
        val rows = conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, refundReference)
            stmt.setString(2, refundQrPayload)
            stmt.setInt(3, bookingId)
            stmt.executeUpdate()
        }
        if (rows == 0) throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")
        fetchBookingByIdInternal(conn, bookingId)
            ?: throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")
    }

    override suspend fun markPaymentResult(
        codiReference: String,
        status: BookingStatus,
        providerTxId: String?,
        paidAt: Instant?,
    ): Booking = dbQuery {
        val conn = DatabaseFactory.currentJdbcConnection()
        val sql = """
            UPDATE bookings
            SET status = ?,
                provider_tx_id = COALESCE(?, provider_tx_id),
                paid_at = COALESCE(?, paid_at)
            WHERE codi_reference = ?
        """.trimIndent()
        val rows = conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, status.name)
            if (providerTxId != null) stmt.setString(2, providerTxId) else stmt.setNull(2, Types.VARCHAR)
            if (paidAt != null) stmt.setTimestamp(3, Timestamp.from(paidAt)) else stmt.setNull(3, Types.TIMESTAMP_WITH_TIMEZONE)
            stmt.setString(4, codiReference)
            stmt.executeUpdate()
        }
        if (rows == 0) {
            throw NotFoundException("Orden CoDi $codiReference no encontrada", code = "CODI_ORDER_NOT_FOUND")
        }

        val fetchSql = baseBookingSelect() + " WHERE b.codi_reference = ?"
        conn.prepareStatement(fetchSql).use { stmt ->
            stmt.setString(1, codiReference)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) {
                    throw NotFoundException("Orden CoDi $codiReference no encontrada", code = "CODI_ORDER_NOT_FOUND")
                }
                rs.toBooking()
            }
        }
    }

    override suspend fun markRefunded(
        bookingId: Int,
        providerTxId: String?,
        refundedAt: Instant,
    ): Booking = dbQuery {
        val conn = DatabaseFactory.currentJdbcConnection()
        val existing = fetchBookingByIdInternal(conn, bookingId)
            ?: throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")
        if (existing.status == BookingStatus.REFUNDED) return@dbQuery existing

        val sql = """
            UPDATE bookings
            SET status = 'REFUNDED',
                provider_tx_id = COALESCE(?, provider_tx_id),
                refunded_at = COALESCE(?, refunded_at)
            WHERE id = ?
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            if (providerTxId != null) stmt.setString(1, providerTxId) else stmt.setNull(1, Types.VARCHAR)
            stmt.setTimestamp(2, Timestamp.from(refundedAt))
            stmt.setInt(3, bookingId)
            stmt.executeUpdate()
        }

        restoreRouteSeatInternal(conn, existing.routeId)
        fetchBookingByIdInternal(conn, bookingId) ?: existing.copy(
            status = BookingStatus.REFUNDED,
            refundedAt = refundedAt,
        )
    }

    private fun restoreRouteSeatInternal(conn: Connection, routeId: Int) {
        val restoreSql = """
            UPDATE trip_routes
            SET available_seats = LEAST(total_seats_offered, available_seats + 1),
                status = CASE WHEN status = 'FULL' THEN 'ACTIVE' ELSE status END
            WHERE id = ?
        """.trimIndent()
        conn.prepareStatement(restoreSql).use { stmt ->
            stmt.setInt(1, routeId)
            stmt.executeUpdate()
        }
    }

    private fun fetchBookingByIdInternal(conn: Connection, bookingId: Int): Booking? {
        val sql = baseBookingSelect() + " WHERE b.id = ?"
        return conn.prepareStatement(sql).use { stmt ->
            stmt.setInt(1, bookingId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) rs.toBooking() else null
            }
        }
    }

    private fun baseBookingSelect(): String = """
        SELECT
            b.id, b.route_id, b.passenger_id, p.full_name AS passenger_name,
            r.driver_id, d.full_name AS driver_name,
            v.brand, v.model, v.plates,
            ST_Y(b.pickup_point) AS pickup_lat, ST_X(b.pickup_point) AS pickup_lng,
            ST_Y(b.dropoff_point) AS dropoff_lat, ST_X(b.dropoff_point) AS dropoff_lng,
            COALESCE(b.pickup_label, '') AS pickup_label,
            COALESCE(b.dropoff_label, '') AS dropoff_label,
            b.sub_distance_meters, b.driver_contribution, b.service_fee, b.amount,
            b.status, b.codi_reference, b.codi_qr_payload,
            b.refund_reference, b.refund_qr_payload,
            b.provider_tx_id, b.created_at, b.paid_at, b.refunded_at,
            (r.departure_time + (ST_LineLocatePoint(r.route_line, b.pickup_point) * r.duration_seconds) * INTERVAL '1 second') AS est_pickup,
            (r.departure_time + (ST_LineLocatePoint(r.route_line, b.dropoff_point) * r.duration_seconds) * INTERVAL '1 second') AS est_dropoff
        FROM bookings b
        JOIN trip_routes r ON r.id = b.route_id
        JOIN users p ON p.id = b.passenger_id
        JOIN users d ON d.id = r.driver_id
        JOIN vehicles v ON v.driver_id = r.driver_id
    """.trimIndent()

    private fun ResultSet.toBooking(): Booking = Booking(
        id = getInt("id"),
        routeId = getInt("route_id"),
        passengerId = getInt("passenger_id"),
        passengerName = getString("passenger_name"),
        driverId = getInt("driver_id"),
        driverName = getString("driver_name"),
        vehicleLabel = "${getString("brand")} ${getString("model")} • ${getString("plates")}",
        pickupPoint = GeoPoint(getDouble("pickup_lat"), getDouble("pickup_lng")),
        dropoffPoint = GeoPoint(getDouble("dropoff_lat"), getDouble("dropoff_lng")),
        pickupLabel = getString("pickup_label"),
        dropoffLabel = getString("dropoff_label"),
        subDistanceMeters = getInt("sub_distance_meters"),
        driverContribution = getBigDecimal("driver_contribution").toDouble(),
        serviceFee = getBigDecimal("service_fee").toDouble(),
        amount = getBigDecimal("amount").toDouble(),
        status = BookingStatus.valueOf(getString("status")),
        codiReference = getString("codi_reference"),
        codiQrPayload = getString("codi_qr_payload"),
        refundReference = getString("refund_reference"),
        refundQrPayload = getString("refund_qr_payload"),
        providerTransactionId = getString("provider_tx_id"),
        estimatedPickupTime = getTimestamp("est_pickup").toInstant(),
        estimatedDropoffTime = getTimestamp("est_dropoff").toInstant(),
        createdAt = getTimestamp("created_at").toInstant(),
        paidAt = getTimestamp("paid_at")?.toInstant(),
        refundedAt = getTimestamp("refunded_at")?.toInstant(),
    )

    companion object {
        internal fun snapSubsegmentSql(): String = """
            WITH pts AS (
                SELECT
                    ST_SetSRID(ST_MakePoint(?, ?), 4326) AS p_a,
                    ST_SetSRID(ST_MakePoint(?, ?), 4326) AS p_b
            )
            SELECT
                ST_LineLocatePoint(r.route_line, pts.p_a) AS frac_a,
                ST_LineLocatePoint(r.route_line, pts.p_b) AS frac_b,
                ST_Y(ST_ClosestPoint(r.route_line, pts.p_a)) AS p_lat,
                ST_X(ST_ClosestPoint(r.route_line, pts.p_a)) AS p_lng,
                ST_Y(ST_ClosestPoint(r.route_line, pts.p_b)) AS d_lat,
                ST_X(ST_ClosestPoint(r.route_line, pts.p_b)) AS d_lng
            FROM trip_routes r
            CROSS JOIN pts
            WHERE r.id = ?
        """.trimIndent()
    }
}
