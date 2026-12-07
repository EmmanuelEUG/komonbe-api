package com.upchiapas.komonbe.application.booking

import com.upchiapas.komonbe.domain.exception.AuthenticationException
import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.ConflictException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.BookingConfirmation
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.CodiPaymentPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import java.time.Instant
import java.util.Locale

/**
 * Resolves and settles a passenger-presented refund CoDi QR (`RMB-...`) scanned by the driver
 * or confirmed via Sandbox checkout, returning funds before route cancellation.
 */
class PayRefundByCodiQrUseCase(
    private val bookingRepo: BookingRepositoryPort,
    private val userRepo: UserRepositoryPort,
    private val codiPort: CodiPaymentPort,
    private val processCodiWebhook: ProcessCodiWebhookUseCase,
) {
    suspend fun payFromDriverScanner(driverId: Int, rawQrPayload: String): BookingConfirmation {
        val driver = userRepo.findById(driverId)
            ?: throw AuthorizationException("Sesión de conductor no válida")
        if (driver.role != UserRole.DRIVER) {
            throw AuthorizationException("Solo un conductor puede pagar el QR de reembolso del pasajero")
        }

        val parsed = CodiQrPayloadParser.parse(rawQrPayload)
        if (parsed.signature != null && !codiPort.verifySandboxSignature(parsed.reference, parsed.signature)) {
            throw AuthenticationException("Firma de reembolso CoDi Sandbox inválida o manipulada", code = "INVALID_SANDBOX_SIGNATURE")
        }

        val booking = bookingRepo.findByRefundReference(parsed.reference)
            ?: throw NotFoundException("Orden de reembolso ${parsed.reference} no encontrada", code = "REFUND_ORDER_NOT_FOUND")

        if (booking.driverId != driverId) {
            throw AuthorizationException("Este QR de reembolso pertenece a otro conductor")
        }

        val txId = "CODI-RMB-${booking.id}-${Instant.now().epochSecond}"
        return settleRefund(booking, txId)
    }

    suspend fun getSandboxRefundBooking(codiReference: String, signature: String?): Booking {
        val cleanRef = codiReference.trim()
        val cleanSig = signature?.trim().orEmpty()
        if (cleanRef.isBlank() || !codiPort.verifySandboxSignature(cleanRef, cleanSig)) {
            throw AuthenticationException("Enlace de reembolso CoDi Sandbox inválido o expirado", code = "INVALID_SANDBOX_SIGNATURE")
        }
        return bookingRepo.findByRefundReference(cleanRef)
            ?: throw NotFoundException("Orden de reembolso $cleanRef no encontrada", code = "REFUND_ORDER_NOT_FOUND")
    }

    suspend fun confirmFromSandboxWeb(codiReference: String, signature: String?): BookingConfirmation {
        val booking = getSandboxRefundBooking(codiReference, signature)
        val txId = "CODI-RMB-SBX-${booking.id}-${Instant.now().epochSecond}"
        return settleRefund(booking, txId)
    }

    private suspend fun settleRefund(booking: Booking, providerTxId: String): BookingConfirmation {
        if (booking.status == BookingStatus.REFUNDED) {
            return BookingConfirmation(
                bookingId = booking.id,
                routeId = booking.routeId,
                status = BookingStatus.REFUNDED,
                paidAt = booking.refundedAt,
                passengerName = booking.passengerName,
                amountPaid = booking.amount,
                driverNotified = true,
                passengerNotified = true,
            )
        }
        if (booking.status != BookingStatus.PAID && booking.status != BookingStatus.REFUND_PENDING) {
            throw ConflictException(
                message = "La reserva no tiene un pago liquidado elegible para reembolso",
                code = "BOOKING_NOT_REFUNDABLE",
            )
        }

        val updated = bookingRepo.markRefunded(
            bookingId = booking.id,
            providerTxId = providerTxId,
            refundedAt = Instant.now(),
        )
        val amountStr = String.format(Locale.US, "%.2f", updated.amount)
        val (driverNotified, passengerNotified) = processCodiWebhook.notifyBookingParties(
            booking = updated,
            driverEventType = "REFUND_COMPLETED_DRIVER",
            driverTitle = "Reembolso CoDi enviado",
            driverBody = "Devolviste \$$amountStr MXN a ${updated.passengerName}. Ya puedes cancelar si lo necesitas.",
            passengerEventType = "REFUND_COMPLETED_PASSENGER",
            passengerTitle = "¡Reembolso CoDi recibido!",
            passengerBody = "${updated.driverName} te devolvió \$$amountStr MXN vía CoDi.",
        )

        return BookingConfirmation(
            bookingId = updated.id,
            routeId = updated.routeId,
            status = updated.status,
            paidAt = updated.refundedAt,
            passengerName = updated.passengerName,
            amountPaid = updated.amount,
            driverNotified = driverNotified,
            passengerNotified = passengerNotified,
        )
    }
}
