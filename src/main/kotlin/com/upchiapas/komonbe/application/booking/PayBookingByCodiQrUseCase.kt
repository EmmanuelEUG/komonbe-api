package com.upchiapas.komonbe.application.booking

import com.upchiapas.komonbe.domain.exception.AuthenticationException
import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.ConflictException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.BookingConfirmation
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.CodiPaymentPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import java.time.Instant

/**
 * Resolves and settles a CoDi QR sandbox charge when scanned either from the Passenger in-app camera
 * or from the hosted CoDi Sandbox checkout page opened by a phone camera.
 */
class PayBookingByCodiQrUseCase(
    private val bookingRepo: BookingRepositoryPort,
    private val userRepo: UserRepositoryPort,
    private val codiPort: CodiPaymentPort,
    private val processCodiWebhook: ProcessCodiWebhookUseCase,
) {
    suspend fun payFromPassengerScanner(passengerId: Int, rawQrPayload: String): BookingConfirmation {
        val passenger = userRepo.findById(passengerId)
            ?: throw AuthorizationException("Sesión de pasajero no válida")
        if (passenger.role != UserRole.PASSENGER) {
            throw AuthorizationException("Solo un pasajero puede liquidar su asiento escaneando el QR CoDi")
        }

        val parsed = CodiQrPayloadParser.parse(rawQrPayload)
        if (parsed.signature != null && !codiPort.verifySandboxSignature(parsed.reference, parsed.signature)) {
            throw AuthenticationException("Firma CoDi Sandbox inválida o manipulada", code = "INVALID_SANDBOX_SIGNATURE")
        }

        val booking = bookingRepo.findByCodiReference(parsed.reference)
            ?: throw NotFoundException("Orden CoDi ${parsed.reference} no encontrada", code = "CODI_ORDER_NOT_FOUND")

        if (booking.passengerId != passengerId) {
            throw AuthorizationException("Este código QR CoDi pertenece a otro pasajero")
        }
        if (booking.status == BookingStatus.CANCELLED || booking.status == BookingStatus.REFUNDED) {
            throw ConflictException("No puedes pagar una reserva cancelada o reembolsada", code = "BOOKING_CANCELLED")
        }

        val txId = "CODI-APP-${booking.id}-${Instant.now().epochSecond}"
        return processCodiWebhook.settleBooking(booking, BookingStatus.PAID, txId)
    }

    fun validateAndFindSandboxOrder(codiReference: String, signature: String?): Pair<String, String> {
        val cleanRef = codiReference.trim()
        val cleanSig = signature?.trim().orEmpty()
        if (cleanRef.isBlank() || !codiPort.verifySandboxSignature(cleanRef, cleanSig)) {
            throw AuthenticationException("Enlace de pago CoDi Sandbox inválido o expirado", code = "INVALID_SANDBOX_SIGNATURE")
        }
        return cleanRef to cleanSig
    }

    suspend fun getSandboxBooking(codiReference: String, signature: String?): Booking {
        val (cleanRef, _) = validateAndFindSandboxOrder(codiReference, signature)
        return bookingRepo.findByCodiReference(cleanRef)
            ?: throw NotFoundException("Orden CoDi $cleanRef no encontrada", code = "CODI_ORDER_NOT_FOUND")
    }

    suspend fun confirmFromSandboxWeb(codiReference: String, signature: String?): BookingConfirmation {
        val booking = getSandboxBooking(codiReference, signature)
        if (booking.status == BookingStatus.CANCELLED || booking.status == BookingStatus.REFUNDED) {
            throw ConflictException("La reserva vinculada a este QR fue cancelada o reembolsada", code = "BOOKING_CANCELLED")
        }
        val txId = "CODI-SBX-${booking.id}-${Instant.now().epochSecond}"
        return processCodiWebhook.settleBooking(booking, BookingStatus.PAID, txId)
    }
}
