package com.upchiapas.komonbe.application.booking

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.ConflictException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.CodiCharge
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.CodiPaymentPort
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Generates or returns an idempotent CoDi refund QR (`RMB-...`) for a paid booking so the driver
 * can scan and return the passenger's fare before cancelling a route.
 */
class CreateRefundQrUseCase(
    private val bookingRepo: BookingRepositoryPort,
    private val codiPort: CodiPaymentPort,
) {
    suspend operator fun invoke(bookingId: Int, requesterId: Int): Pair<Booking, CodiCharge> {
        val booking = bookingRepo.findById(bookingId)
            ?: throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")

        if (booking.passengerId != requesterId && booking.driverId != requesterId) {
            throw AuthorizationException("No tienes permiso para generar el QR de reembolso de esta reserva")
        }

        if (booking.status == BookingStatus.REFUNDED) {
            throw ConflictException("Esta reserva ya fue reembolsada mediante CoDi", code = "ALREADY_REFUNDED")
        }
        if (booking.status != BookingStatus.PAID && booking.status != BookingStatus.REFUND_PENDING) {
            throw ConflictException(
                message = "Solo las reservas pagadas pueden generar un QR de reembolso",
                code = "BOOKING_NOT_PAID",
            )
        }

        val existingRef = booking.refundReference
        val existingQr = booking.refundQrPayload
        if (booking.status == BookingStatus.REFUND_PENDING && !existingRef.isNullOrBlank() && !existingQr.isNullOrBlank()) {
            return booking to CodiCharge(
                codiReference = existingRef,
                qrPayload = existingQr,
                paymentProvider = "api.pey",
                expiresAt = Instant.now().plusSeconds(600),
            )
        }

        val datePart = LocalDate.now(ZoneOffset.UTC).format(DateTimeFormatter.BASIC_ISO_DATE)
        val reference = "RMB-$datePart-${booking.id.toString().padStart(4, '0')}"
        val subKm = String.format(Locale.US, "%.1f", booking.subDistanceKm())
        val description = "Reembolso KomonBe $subKm km Ruta #${booking.routeId}"

        val charge = codiPort.createRefundQrCharge(
            bookingId = booking.id,
            routeId = booking.routeId,
            refundReference = reference,
            amountMxn = booking.amount,
            description = description,
        )

        val updatedBooking = bookingRepo.saveRefundOrder(
            bookingId = booking.id,
            refundReference = charge.codiReference,
            refundQrPayload = charge.qrPayload,
        )
        return updatedBooking to charge
    }
}
