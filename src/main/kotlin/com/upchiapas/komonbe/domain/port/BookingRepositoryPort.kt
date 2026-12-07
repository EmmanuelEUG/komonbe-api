package com.upchiapas.komonbe.domain.port

import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.GeoPoint
import java.time.Instant

/**
 * Outbound persistence port managing atomic seat reservations and CoDi payment state transitions.
 */
interface BookingRepositoryPort {
    suspend fun createAtomicBooking(
        routeId: Int,
        passengerId: Int,
        pickup: GeoPoint,
        dropoff: GeoPoint,
        pickupLabel: String,
        dropoffLabel: String,
    ): Booking

    suspend fun findById(bookingId: Int): Booking?
    suspend fun findByCodiReference(codiReference: String): Booking?
    suspend fun findByRefundReference(refundReference: String): Booking?
    suspend fun findByPassengerId(passengerId: Int): List<Booking>
    suspend fun findActiveBookingsByRouteId(routeId: Int): List<Booking>
    suspend fun cancelAtomicBooking(bookingId: Int, passengerId: Int): Booking
    suspend fun saveCodiOrder(bookingId: Int, codiReference: String, qrPayload: String): Booking
    suspend fun saveRefundOrder(bookingId: Int, refundReference: String, refundQrPayload: String): Booking
    suspend fun markPaymentResult(
        codiReference: String,
        status: BookingStatus,
        providerTxId: String?,
        paidAt: Instant?,
    ): Booking
    suspend fun markRefunded(
        bookingId: Int,
        providerTxId: String?,
        refundedAt: Instant,
    ): Booking
}
