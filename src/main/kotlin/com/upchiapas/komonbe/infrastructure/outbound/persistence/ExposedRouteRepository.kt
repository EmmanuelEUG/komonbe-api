package com.upchiapas.komonbe.infrastructure.outbound.persistence

import com.upchiapas.komonbe.config.DatabaseFactory
import com.upchiapas.komonbe.config.DatabaseFactory.dbQuery
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.DriverRouteWithBookings
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.GeoSearchFilter
import com.upchiapas.komonbe.domain.model.RouteMatch
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.model.TripRoute
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort
import com.upchiapas.komonbe.domain.service.FareProrationService
import java.math.BigDecimal
import java.sql.ResultSet
import java.sql.Timestamp
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * PostgreSQL 16 + PostGIS 3.4 repository executing native linear-referencing and GIST spatial queries.
 */
class ExposedRouteRepository : RouteRepositoryPort {

    override suspend fun save(route: TripRoute, polylinePoints: List<GeoPoint>): TripRoute = dbQuery {
        val points = if (polylinePoints.size >= 2) polylinePoints else listOf(route.origin, route.destination)
        val wktLine = points.joinToString(prefix = "LINESTRING(", postfix = ")", separator = ", ") {
            "${it.lng} ${it.lat}"
        }

        val sql = """
            INSERT INTO trip_routes (
                driver_id, origin_name, destination_name, route_line, encoded_polyline,
                distance_meters, duration_seconds, departure_time, total_seats_offered,
                available_seats, driver_contribution, service_fee, total_seat_price, status
            ) VALUES (
                ?, ?, ?, ST_GeomFromText(?, 4326), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
            ) RETURNING id, created_at
        """.trimIndent()

        val conn = DatabaseFactory.currentJdbcConnection()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setInt(1, route.driverId)
            stmt.setString(2, route.originName)
            stmt.setString(3, route.destinationName)
            stmt.setString(4, wktLine)
            stmt.setString(5, route.encodedPolyline)
            stmt.setInt(6, route.distanceMeters)
            stmt.setInt(7, route.durationSeconds)
            stmt.setTimestamp(8, Timestamp.from(route.departureTime))
            stmt.setInt(9, route.totalSeatsOffered)
            stmt.setInt(10, route.availableSeats)
            stmt.setBigDecimal(11, BigDecimal.valueOf(route.driverContribution))
            stmt.setBigDecimal(12, BigDecimal.valueOf(route.serviceFee))
            stmt.setBigDecimal(13, BigDecimal.valueOf(route.totalSeatPrice))
            stmt.setString(14, route.status.name)

            stmt.executeQuery().use { rs ->
                if (!rs.next()) error("No se pudo guardar la ruta en PostgreSQL")
                route.copy(
                    id = rs.getInt("id"),
                    createdAt = rs.getTimestamp("created_at").toInstant(),
                )
            }
        }
    }

    override suspend fun findById(routeId: Int): TripRoute? = dbQuery {
        val sql = """
            SELECT
                r.id, r.driver_id, u.full_name AS driver_name,
                v.brand, v.model, v.plates, v.passenger_capacity,
                r.origin_name, r.destination_name, r.encoded_polyline,
                r.distance_meters, r.duration_seconds, r.departure_time,
                r.total_seats_offered, r.available_seats,
                r.driver_contribution, r.service_fee, r.total_seat_price,
                r.status, r.created_at,
                ST_Y(ST_StartPoint(r.route_line)) AS origin_lat,
                ST_X(ST_StartPoint(r.route_line)) AS origin_lng,
                ST_Y(ST_EndPoint(r.route_line)) AS dest_lat,
                ST_X(ST_EndPoint(r.route_line)) AS dest_lng
            FROM trip_routes r
            JOIN users u ON u.id = r.driver_id
            JOIN vehicles v ON v.driver_id = r.driver_id
            WHERE r.id = ?
        """.trimIndent()

        val conn = DatabaseFactory.currentJdbcConnection()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setInt(1, routeId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) null else rs.toTripRoute()
            }
        }
    }

    override suspend fun findDriverRoutesWithBookings(driverId: Int): List<DriverRouteWithBookings> = dbQuery {
        val routesSql = """
            SELECT
                r.id, r.driver_id, u.full_name AS driver_name,
                v.brand, v.model, v.plates, v.passenger_capacity,
                r.origin_name, r.destination_name, r.encoded_polyline,
                r.distance_meters, r.duration_seconds, r.departure_time,
                r.total_seats_offered, r.available_seats,
                r.driver_contribution, r.service_fee, r.total_seat_price,
                r.status, r.created_at,
                ST_Y(ST_StartPoint(r.route_line)) AS origin_lat,
                ST_X(ST_StartPoint(r.route_line)) AS origin_lng,
                ST_Y(ST_EndPoint(r.route_line)) AS dest_lat,
                ST_X(ST_EndPoint(r.route_line)) AS dest_lng
            FROM trip_routes r
            JOIN users u ON u.id = r.driver_id
            JOIN vehicles v ON v.driver_id = r.driver_id
            WHERE r.driver_id = ?
            ORDER BY r.departure_time ASC
        """.trimIndent()

        val bookingsSql = """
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
                b.provider_tx_id,
                b.created_at, b.paid_at, b.refunded_at,
                (r.departure_time + (ST_LineLocatePoint(r.route_line, b.pickup_point) * r.duration_seconds) * INTERVAL '1 second') AS est_pickup,
                (r.departure_time + (ST_LineLocatePoint(r.route_line, b.dropoff_point) * r.duration_seconds) * INTERVAL '1 second') AS est_dropoff
            FROM bookings b
            JOIN trip_routes r ON r.id = b.route_id
            JOIN users p ON p.id = b.passenger_id
            JOIN users d ON d.id = r.driver_id
            JOIN vehicles v ON v.driver_id = r.driver_id
            WHERE b.route_id = ?
              AND b.status NOT IN ('CANCELLED', 'FAILED', 'REFUNDED')
            ORDER BY b.created_at ASC
        """.trimIndent()

        val conn = DatabaseFactory.currentJdbcConnection()
        val driverRoutes = mutableListOf<TripRoute>()
        conn.prepareStatement(routesSql).use { stmt ->
            stmt.setInt(1, driverId)
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    driverRoutes.add(rs.toTripRoute())
                }
            }
        }

        driverRoutes.map { route ->
            val routeBookings = mutableListOf<Booking>()
            conn.prepareStatement(bookingsSql).use { stmt ->
                stmt.setInt(1, route.id)
                stmt.executeQuery().use { rs ->
                    while (rs.next()) {
                        routeBookings.add(rs.toBookingRow())
                    }
                }
            }
            DriverRouteWithBookings(route = route, bookings = routeBookings)
        }
    }

    override suspend fun updateStatus(routeId: Int, status: RouteStatus): TripRoute = dbQuery {
        val sql = "UPDATE trip_routes SET status = ? WHERE id = ?"
        val conn = DatabaseFactory.currentJdbcConnection()
        val updatedRows = conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, status.name)
            stmt.setInt(2, routeId)
            stmt.executeUpdate()
        }
        if (updatedRows == 0) {
            throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")
        }
        findByIdInternal(conn, routeId)
            ?: throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")
    }

    override suspend fun searchNearby(filter: GeoSearchFilter): List<RouteMatch> = dbQuery {
        val sql = searchNearbySql()

        val conn = DatabaseFactory.currentJdbcConnection()
        val desiredTs = Timestamp.from(filter.desiredArrivalTime)
        val maxArrivalAllowedTs = Timestamp.from(filter.desiredArrivalTime.plusSeconds(15L * 60L))
        val results = mutableListOf<RouteMatch>()

        conn.prepareStatement(sql).use { stmt ->
            stmt.setDouble(1, filter.origin.lng)
            stmt.setDouble(2, filter.origin.lat)
            stmt.setDouble(3, filter.destination.lng)
            stmt.setDouble(4, filter.destination.lat)
            stmt.setInt(5, filter.requestedSeats)
            stmt.setInt(6, filter.maxWalkMeters)
            stmt.setInt(7, filter.maxWalkMeters)
            stmt.setTimestamp(8, desiredTs)
            stmt.setTimestamp(9, desiredTs)
            stmt.setTimestamp(10, desiredTs)
            stmt.setTimestamp(11, maxArrivalAllowedTs)

            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val subDistanceMeters = max(100, rs.getInt("sub_distance_meters"))
                    val capacity = rs.getInt("passenger_capacity")
                    val fare = FareProrationService.calculate(subDistanceMeters, capacity)
                    results.add(
                        RouteMatch(
                            routeId = rs.getInt("id"),
                            driverName = rs.getString("driver_name"),
                            vehicleLabel = "${rs.getString("brand")} ${rs.getString("model")} • ${rs.getString("plates")}",
                            originName = rs.getString("origin_name"),
                            destinationName = rs.getString("destination_name"),
                            encodedPolyline = rs.getString("encoded_polyline"),
                            departureTime = rs.getTimestamp("departure_time").toInstant(),
                            estimatedPickupTime = rs.getTimestamp("est_pickup_time").toInstant(),
                            estimatedDropoffTime = rs.getTimestamp("est_dropoff_time").toInstant(),
                            pickupPoint = GeoPoint(rs.getDouble("pickup_lat"), rs.getDouble("pickup_lng")),
                            dropoffPoint = GeoPoint(rs.getDouble("dropoff_lat"), rs.getDouble("dropoff_lng")),
                            walkToPickupMeters = rs.getDouble("walk_origin_m").roundToInt(),
                            walkFromDropoffMeters = rs.getDouble("walk_dest_m").roundToInt(),
                            subDistanceKm = round((subDistanceMeters / 1000.0) * 100.0) / 100.0,
                            availableSeats = rs.getInt("available_seats"),
                            driverContribution = fare.driverContribution,
                            serviceFee = fare.serviceFee,
                            totalSeatPrice = fare.totalAmount,
                            rankScore = rs.getDouble("rank_score"),
                        ),
                    )
                }
            }
        }
        results
    }

    private fun findByIdInternal(conn: java.sql.Connection, routeId: Int): TripRoute? {
        val sql = """
            SELECT
                r.id, r.driver_id, u.full_name AS driver_name,
                v.brand, v.model, v.plates, v.passenger_capacity,
                r.origin_name, r.destination_name, r.encoded_polyline,
                r.distance_meters, r.duration_seconds, r.departure_time,
                r.total_seats_offered, r.available_seats,
                r.driver_contribution, r.service_fee, r.total_seat_price,
                r.status, r.created_at,
                ST_Y(ST_StartPoint(r.route_line)) AS origin_lat,
                ST_X(ST_StartPoint(r.route_line)) AS origin_lng,
                ST_Y(ST_EndPoint(r.route_line)) AS dest_lat,
                ST_X(ST_EndPoint(r.route_line)) AS dest_lng
            FROM trip_routes r
            JOIN users u ON u.id = r.driver_id
            JOIN vehicles v ON v.driver_id = r.driver_id
            WHERE r.id = ?
        """.trimIndent()
        return conn.prepareStatement(sql).use { stmt ->
            stmt.setInt(1, routeId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) rs.toTripRoute() else null
            }
        }
    }

    private fun ResultSet.toTripRoute(): TripRoute = TripRoute(
        id = getInt("id"),
        driverId = getInt("driver_id"),
        driverName = getString("driver_name"),
        vehicleLabel = "${getString("brand")} ${getString("model")} • ${getString("plates")}",
        vehicleCapacity = getInt("passenger_capacity"),
        originName = getString("origin_name"),
        destinationName = getString("destination_name"),
        origin = GeoPoint(getDouble("origin_lat"), getDouble("origin_lng")),
        destination = GeoPoint(getDouble("dest_lat"), getDouble("dest_lng")),
        encodedPolyline = getString("encoded_polyline"),
        distanceMeters = getInt("distance_meters"),
        durationSeconds = getInt("duration_seconds"),
        departureTime = getTimestamp("departure_time").toInstant(),
        totalSeatsOffered = getInt("total_seats_offered"),
        availableSeats = getInt("available_seats"),
        driverContribution = getBigDecimal("driver_contribution").toDouble(),
        serviceFee = getBigDecimal("service_fee").toDouble(),
        totalSeatPrice = getBigDecimal("total_seat_price").toDouble(),
        status = RouteStatus.valueOf(getString("status")),
        createdAt = getTimestamp("created_at").toInstant(),
    )

    private fun ResultSet.toBookingRow(): Booking = Booking(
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
        internal fun searchNearbySql(): String = """
            WITH passenger_points AS (
                SELECT
                    ST_SetSRID(ST_MakePoint(?, ?), 4326) AS p_a,
                    ST_SetSRID(ST_MakePoint(?, ?), 4326) AS p_b
            ),
            candidates AS (
                SELECT
                    r.id,
                    u.full_name AS driver_name,
                    v.brand, v.model, v.plates, v.passenger_capacity,
                    r.origin_name, r.destination_name, r.encoded_polyline,
                    r.departure_time, r.duration_seconds, r.available_seats,
                    ST_Distance(r.route_line::geography, pp.p_a::geography) AS walk_origin_m,
                    ST_Distance(r.route_line::geography, pp.p_b::geography) AS walk_dest_m,
                    ST_LineLocatePoint(r.route_line, pp.p_a) AS frac_a,
                    ST_LineLocatePoint(r.route_line, pp.p_b) AS frac_b,
                    ST_Y(ST_ClosestPoint(r.route_line, pp.p_a)) AS pickup_lat,
                    ST_X(ST_ClosestPoint(r.route_line, pp.p_a)) AS pickup_lng,
                    ST_Y(ST_ClosestPoint(r.route_line, pp.p_b)) AS dropoff_lat,
                    ST_X(ST_ClosestPoint(r.route_line, pp.p_b)) AS dropoff_lng
                FROM trip_routes r
                JOIN users u ON u.id = r.driver_id
                JOIN vehicles v ON v.driver_id = r.driver_id
                CROSS JOIN passenger_points pp
                WHERE r.status = 'ACTIVE'
                  AND r.available_seats >= ?
                  AND r.departure_time > NOW()
                  AND ST_DWithin(r.route_line::geography, pp.p_a::geography, ?)
                  AND ST_DWithin(r.route_line::geography, pp.p_b::geography, ?)
            ),
            scored AS (
                SELECT
                    c.*,
                    GREATEST(100, ROUND(ST_Length(ST_LineSubstring(r.route_line, c.frac_a, c.frac_b)::geography)::numeric)::INT) AS sub_distance_meters,
                    (c.departure_time + (c.frac_a * c.duration_seconds) * INTERVAL '1 second') AS est_pickup_time,
                    (c.departure_time + (c.frac_b * c.duration_seconds) * INTERVAL '1 second') AS est_dropoff_time,
                    (0.60 * ((c.walk_origin_m + c.walk_dest_m) / 100.0)) +
                    (0.40 * CASE
                        WHEN EXTRACT(EPOCH FROM ((c.departure_time + (c.frac_b * c.duration_seconds) * INTERVAL '1 second') - CAST(? AS TIMESTAMPTZ))) <= 0
                        THEN ABS(EXTRACT(EPOCH FROM ((c.departure_time + (c.frac_b * c.duration_seconds) * INTERVAL '1 second') - CAST(? AS TIMESTAMPTZ))) / 60.0)
                        ELSE (EXTRACT(EPOCH FROM ((c.departure_time + (c.frac_b * c.duration_seconds) * INTERVAL '1 second') - CAST(? AS TIMESTAMPTZ))) / 60.0) * 4.0
                    END) AS rank_score
                FROM candidates c
                JOIN trip_routes r ON r.id = c.id
                WHERE c.frac_a < c.frac_b
                  AND (c.departure_time + (c.frac_b * c.duration_seconds) * INTERVAL '1 second')
                      <= CAST(? AS TIMESTAMPTZ)
            )
            SELECT * FROM scored
            ORDER BY rank_score ASC
            LIMIT 10
        """.trimIndent()
    }
}
