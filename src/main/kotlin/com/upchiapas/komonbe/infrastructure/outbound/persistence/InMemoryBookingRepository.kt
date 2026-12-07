package com.upchiapas.komonbe.infrastructure.outbound.persistence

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
import com.upchiapas.komonbe.domain.service.GeoSpatialMath
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Thread-safe in-memory implementation of BookingRepositoryPort enforcing atomic seat reservations.
 */
class InMemoryBookingRepository(
    private val store: InMemoryPersistenceStore,
) : BookingRepositoryPort {

    override suspend fun createAtomicBooking(
        routeId: Int,
        passengerId: Int,
        pickup: GeoPoint,
        dropoff: GeoPoint,
        pickupLabel: String,
        dropoffLabel: String,
    ): Booking = store.lock.withLock {
        val route = store.routes[routeId]
            ?: throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")

        val passenger = store.users[passengerId]
            ?: throw NotFoundException("Pasajero no encontrado", code = "USER_NOT_FOUND")

        if (route.status != RouteStatus.ACTIVE || route.availableSeats < 1) {
            throw ConflictException(
                message = "Lo sentimos, no hay asientos disponibles en esta ruta.",
                code = "NO_SEATS_AVAILABLE",
            )
        }

        val duplicateActive = store.bookings.values.any {
            it.routeId == routeId &&
                it.passengerId == passengerId &&
                it.status in setOf(
                    BookingStatus.RESERVED,
                    BookingStatus.PENDING_PAYMENT,
                    BookingStatus.PAID,
                    BookingStatus.REFUND_PENDING,
                )
        }
        if (duplicateActive) {
            throw ConflictException(
                message = "Ya tienes una reserva activa en esta ruta.",
                code = "DUPLICATE_BOOKING",
            )
        }

        val points = store.routePolylines[routeId]
            ?: GeoSpatialMath.decodePolyline(route.encodedPolyline).ifEmpty { listOf(route.origin, route.destination) }

        val pickupProj = GeoSpatialMath.projectPointOntoPolyline(points, pickup)
        val dropoffProj = GeoSpatialMath.projectPointOntoPolyline(points, dropoff)

        if (pickupProj.fraction >= dropoffProj.fraction) {
            throw ValidationException(
                message = "El punto de subida debe ubicarse antes que el punto de descenso en la ruta.",
                code = "INVALID_SUBSEGMENT",
            )
        }

        val rawLen = GeoSpatialMath.totalPolylineMeters(points)
        val roadScale = if (rawLen > 0.0) route.distanceMeters / rawLen else 1.0
        val subRawMeters = GeoSpatialMath.subDistanceMeters(points, pickupProj.fraction, dropoffProj.fraction)
        val subDistanceMeters = max(100, (subRawMeters * roadScale).roundToInt())

        val fare = FareProrationService.calculate(subDistanceMeters, route.vehicleCapacity)
        val estPickup = route.departureTime.plusSeconds((pickupProj.fraction * route.durationSeconds).roundToLong())
        val estDropoff = route.departureTime.plusSeconds((dropoffProj.fraction * route.durationSeconds).roundToLong())

        val newSeats = route.availableSeats - 1
        val newRouteStatus = if (newSeats == 0) RouteStatus.FULL else route.status
        store.routes[routeId] = route.copy(availableSeats = newSeats, status = newRouteStatus)

        val bookingId = store.bookingSeq.getAndIncrement()
        val booking = Booking(
            id = bookingId,
            routeId = routeId,
            passengerId = passengerId,
            passengerName = passenger.fullName,
            driverId = route.driverId,
            driverName = route.driverName,
            vehicleLabel = route.vehicleLabel,
            pickupPoint = pickupProj.closestPoint,
            dropoffPoint = dropoffProj.closestPoint,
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
        store.bookings[bookingId] = booking
        booking
    }

    override suspend fun findById(bookingId: Int): Booking? = store.lock.withLock {
        store.bookings[bookingId]
    }

    override suspend fun findByCodiReference(codiReference: String): Booking? = store.lock.withLock {
        store.bookings.values.firstOrNull { it.codiReference == codiReference }
    }

    override suspend fun findByRefundReference(refundReference: String): Booking? = store.lock.withLock {
        store.bookings.values.firstOrNull { it.refundReference == refundReference }
    }

    override suspend fun findByPassengerId(passengerId: Int): List<Booking> = store.lock.withLock {
        store.bookings.values
            .filter { it.passengerId == passengerId }
            .sortedByDescending { it.createdAt }
    }

    override suspend fun findActiveBookingsByRouteId(routeId: Int): List<Booking> = store.lock.withLock {
        store.bookings.values.filter {
            it.routeId == routeId && it.status != BookingStatus.CANCELLED
        }
    }

    override suspend fun cancelAtomicBooking(bookingId: Int, passengerId: Int): Booking = store.lock.withLock {
        val booking = store.bookings[bookingId]
            ?: throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")
        if (booking.passengerId != passengerId) {
            throw AuthorizationException("Solo puedes cancelar tus propias reservas")
        }
        if (booking.status != BookingStatus.RESERVED) {
            throw ConflictException(
                message = "Solo se pueden cancelar reservas en estado RESERVED antes de iniciar el cobro CoDi",
                code = "CANNOT_CANCEL_BOOKING",
            )
        }

        val updatedBooking = booking.copy(status = BookingStatus.CANCELLED)
        store.bookings[bookingId] = updatedBooking
        restoreRouteSeat(booking.routeId)

        updatedBooking
    }

    override suspend fun saveCodiOrder(bookingId: Int, codiReference: String, qrPayload: String): Booking =
        store.lock.withLock {
            val current = store.bookings[bookingId]
                ?: throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")
            val updated = current.copy(
                status = BookingStatus.PENDING_PAYMENT,
                codiReference = codiReference,
                codiQrPayload = qrPayload,
            )
            store.bookings[bookingId] = updated
            updated
        }

    override suspend fun saveRefundOrder(
        bookingId: Int,
        refundReference: String,
        refundQrPayload: String,
    ): Booking = store.lock.withLock {
        val current = store.bookings[bookingId]
            ?: throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")
        val updated = current.copy(
            status = BookingStatus.REFUND_PENDING,
            refundReference = refundReference,
            refundQrPayload = refundQrPayload,
        )
        store.bookings[bookingId] = updated
        updated
    }

    override suspend fun markPaymentResult(
        codiReference: String,
        status: BookingStatus,
        providerTxId: String?,
        paidAt: Instant?,
    ): Booking = store.lock.withLock {
        val current = store.bookings.values.firstOrNull { it.codiReference == codiReference }
            ?: throw NotFoundException("Orden CoDi $codiReference no encontrada", code = "CODI_ORDER_NOT_FOUND")

        val updated = current.copy(
            status = status,
            providerTransactionId = providerTxId ?: current.providerTransactionId,
            paidAt = paidAt ?: current.paidAt,
        )
        store.bookings[current.id] = updated
        updated
    }

    override suspend fun markRefunded(
        bookingId: Int,
        providerTxId: String?,
        refundedAt: Instant,
    ): Booking = store.lock.withLock {
        val current = store.bookings[bookingId]
            ?: throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")
        if (current.status == BookingStatus.REFUNDED) return@withLock current

        val updated = current.copy(
            status = BookingStatus.REFUNDED,
            providerTransactionId = providerTxId ?: current.providerTransactionId,
            refundedAt = refundedAt,
        )
        store.bookings[bookingId] = updated
        restoreRouteSeat(current.routeId)
        updated
    }

    private fun restoreRouteSeat(routeId: Int) {
        store.routes[routeId]?.let { route ->
            val restoredSeats = minOf(route.totalSeatsOffered, route.availableSeats + 1)
            val restoredStatus = if (route.status == RouteStatus.FULL && restoredSeats > 0) {
                RouteStatus.ACTIVE
            } else {
                route.status
            }
            store.routes[route.id] = route.copy(availableSeats = restoredSeats, status = restoredStatus)
        }
    }
}
