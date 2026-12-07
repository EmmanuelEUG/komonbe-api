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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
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

        val parsed = extractReferenceAndSignature(rawQrPayload)
        if (parsed.signature != null && !codiPort.verifySandboxSignature(parsed.codiReference, parsed.signature)) {
            throw AuthenticationException("Firma CoDi Sandbox inválida o manipulada", code = "INVALID_SANDBOX_SIGNATURE")
        }

        val booking = bookingRepo.findByCodiReference(parsed.codiReference)
            ?: throw NotFoundException("Orden CoDi ${parsed.codiReference} no encontrada", code = "CODI_ORDER_NOT_FOUND")

        if (booking.passengerId != passengerId) {
            throw AuthorizationException("Este código QR CoDi pertenece a otro pasajero")
        }
        if (booking.status == BookingStatus.CANCELLED) {
            throw ConflictException("No puedes pagar una reserva cancelada", code = "BOOKING_CANCELLED")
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
        if (booking.status == BookingStatus.CANCELLED) {
            throw ConflictException("La reserva vinculada a este QR fue cancelada", code = "BOOKING_CANCELLED")
        }
        val txId = "CODI-SBX-${booking.id}-${Instant.now().epochSecond}"
        return processCodiWebhook.settleBooking(booking, BookingStatus.PAID, txId)
    }

    private data class ParsedQr(val codiReference: String, val signature: String?)

    private fun extractReferenceAndSignature(rawPayload: String): ParsedQr {
        val trimmed = rawPayload.trim()
        if (trimmed.isBlank()) {
            throw ValidationException("El código QR escaneado está vacío", code = "INVALID_CODI_QR")
        }

        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            val uri = runCatching { URI(trimmed) }.getOrNull()
                ?: throw ValidationException("URL de QR CoDi inválida", code = "INVALID_CODI_QR")
            val params = uri.rawQuery.orEmpty()
                .split("&")
                .mapNotNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) null else {
                        val k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8)
                        val v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8)
                        k to v
                    }
                }
                .toMap()
            val ref = params["ref"]?.trim()?.takeIf { it.isNotBlank() }
                ?: throw ValidationException("El QR CoDi no contiene referencia de cobro", code = "INVALID_CODI_QR")
            return ParsedQr(codiReference = ref, signature = params["sig"]?.trim()?.takeIf { it.isNotBlank() })
        }

        if (trimmed.startsWith("{")) {
            val jsonObj = runCatching { Json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
                ?: throw ValidationException("JSON CoDi malformado", code = "INVALID_CODI_QR")
            val ref = jsonObj["REF"]?.jsonPrimitive?.content
                ?: jsonObj["ref"]?.jsonPrimitive?.content
                ?: jsonObj["codiReference"]?.jsonPrimitive?.content
                ?: throw ValidationException("El payload JSON no contiene referencia REF", code = "INVALID_CODI_QR")
            return ParsedQr(codiReference = ref.trim(), signature = null)
        }

        if (trimmed.startsWith("KMB-", ignoreCase = true)) {
            return ParsedQr(codiReference = trimmed, signature = null)
        }

        throw ValidationException("Código QR no reconocido como orden CoDi de KomonBe", code = "INVALID_CODI_QR")
    }
}
