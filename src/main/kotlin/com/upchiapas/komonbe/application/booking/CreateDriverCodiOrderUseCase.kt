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
 * Generates a CoDi QR payment charge on the driver's device when the passenger boards.
 */
class CreateDriverCodiOrderUseCase(
    private val bookingRepo: BookingRepositoryPort,
    private val codiPort: CodiPaymentPort,
) {
    suspend operator fun invoke(bookingId: Int, driverId: Int): Pair<Booking, CodiCharge> {
        val booking = bookingRepo.findById(bookingId)
            ?: throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")

        if (booking.driverId != driverId) {
            throw AuthorizationException("Solo el conductor propietario de la ruta puede generar este cobro CoDi")
        }

        if (booking.status == BookingStatus.PAID) {
            throw ConflictException("Esta reserva ya fue liquidada mediante CoDi", code = "ALREADY_PAID")
        }
        if (booking.status == BookingStatus.CANCELLED) {
            throw ConflictException("No es posible cobrar una reserva cancelada", code = "BOOKING_CANCELLED")
        }

        // Reuse existing active QR charge idempotently if already awaiting payment
        val existingRef = booking.codiReference
        val existingQr = booking.codiQrPayload
        if (booking.status == BookingStatus.PENDING_PAYMENT && !existingRef.isNullOrBlank() && !existingQr.isNullOrBlank()) {
            return booking to CodiCharge(
                codiReference = existingRef,
                qrPayload = existingQr,
                paymentProvider = "api.pey",
                expiresAt = Instant.now().plusSeconds(600),
            )
        }

        val datePart = LocalDate.now(ZoneOffset.UTC).format(DateTimeFormatter.BASIC_ISO_DATE)
        val suffix = if (booking.status == BookingStatus.FAILED) "-R${Instant.now().epochSecond % 100}" else ""
        val reference = "KMB-$datePart-${booking.id.toString().padStart(4, '0')}$suffix"
        val subKm = String.format(Locale.US, "%.1f", booking.subDistanceKm())
        val description = "KomonBe Subtramo ${subKm}km Ruta #${booking.routeId}"

        val charge = codiPort.createQrCharge(
            bookingId = booking.id,
            routeId = booking.routeId,
            codiReference = reference,
            amountMxn = booking.amount,
            description = description,
        )

        val updatedBooking = bookingRepo.saveCodiOrder(
            bookingId = booking.id,
            codiReference = charge.codiReference,
            qrPayload = charge.qrPayload,
        )

        return updatedBooking to charge
    }
}
