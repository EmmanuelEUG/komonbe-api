package com.upchiapas.komonbe.application.booking

import com.upchiapas.komonbe.domain.exception.AuthenticationException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.BookingConfirmation
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.RealtimeNotification
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.CodiPaymentPort
import com.upchiapas.komonbe.domain.port.NoOpRealtimeEventPort
import com.upchiapas.komonbe.domain.port.PushNotificationPort
import com.upchiapas.komonbe.domain.port.RealtimeEventPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.Instant
import java.util.Locale

/**
 * Processes asynchronous payment settlement webhooks from api.pey idempotently
 * and dispatches bilateral WebSocket + FCM push notifications to both driver and passenger.
 */
class ProcessCodiWebhookUseCase(
    private val bookingRepo: BookingRepositoryPort,
    private val userRepo: UserRepositoryPort,
    private val codiPort: CodiPaymentPort,
    private val pushPort: PushNotificationPort,
    private val realtimePort: RealtimeEventPort = NoOpRealtimeEventPort,
) {
    suspend operator fun invoke(
        rawBody: String,
        signatureHeader: String?,
        codiReference: String,
        paymentStatus: String,
        providerTransactionId: String?,
    ): BookingConfirmation {
        if (!codiPort.verifyWebhookSignature(rawBody, signatureHeader)) {
            throw AuthenticationException("Firma de webhook api.pey inválida", code = "INVALID_WEBHOOK_SIGNATURE")
        }

        val existing = bookingRepo.findByCodiReference(codiReference)
            ?: throw NotFoundException("Orden CoDi $codiReference no encontrada", code = "CODI_ORDER_NOT_FOUND")

        val normalizedStatus = if (paymentStatus.uppercase() == "PAID") BookingStatus.PAID else BookingStatus.FAILED
        return settleBooking(existing, normalizedStatus, providerTransactionId)
    }

    /**
     * Applies an idempotent CoDi payment transition and sends bilateral Push FCM notifications.
     */
    suspend fun settleBooking(
        existing: Booking,
        targetStatus: BookingStatus,
        providerTransactionId: String?,
    ): BookingConfirmation {
        if (existing.status == BookingStatus.PAID) {
            return BookingConfirmation(
                bookingId = existing.id,
                routeId = existing.routeId,
                status = BookingStatus.PAID,
                paidAt = existing.paidAt,
                passengerName = existing.passengerName,
                amountPaid = existing.amount,
                driverNotified = true,
                passengerNotified = true,
            )
        }

        val settledAt = if (targetStatus == BookingStatus.PAID) Instant.now() else null
        val updated = bookingRepo.markPaymentResult(
            codiReference = existing.codiReference.orEmpty(),
            status = targetStatus,
            providerTxId = providerTransactionId,
            paidAt = settledAt,
        )

        if (targetStatus != BookingStatus.PAID) {
            return BookingConfirmation(
                bookingId = updated.id,
                routeId = updated.routeId,
                status = updated.status,
                paidAt = updated.paidAt,
                passengerName = updated.passengerName,
                amountPaid = updated.amount,
                driverNotified = false,
                passengerNotified = false,
            )
        }

        val (driverNotified, passengerNotified) = sendBilateralPushNotifications(updated)

        return BookingConfirmation(
            bookingId = updated.id,
            routeId = updated.routeId,
            status = updated.status,
            paidAt = updated.paidAt,
            passengerName = updated.passengerName,
            amountPaid = updated.amount,
            driverNotified = driverNotified,
            passengerNotified = passengerNotified,
        )
    }

    private suspend fun sendBilateralPushNotifications(booking: Booking): Pair<Boolean, Boolean> = coroutineScope {
        val amountStr = String.format(Locale.US, "%.2f", booking.amount)
        val subKmStr = String.format(Locale.US, "%.1f", booking.subDistanceKm())

        val driverPushDeferred = async {
            val driverData = mapOf(
                "eventType" to "PAYMENT_RECEIVED_DRIVER",
                "routeId" to booking.routeId.toString(),
                "bookingId" to booking.id.toString(),
                "amount" to amountStr,
            )
            val wsSent = realtimePort.sendNotificationToUser(
                userId = booking.driverId,
                notification = RealtimeNotification(
                    eventType = "PAYMENT_RECEIVED_DRIVER",
                    title = "¡Pago CoDi recibido!",
                    body = "${booking.passengerName} pagó \$$amountStr MXN por su subtramo ($subKmStr km).",
                    routeId = booking.routeId,
                    bookingId = booking.id,
                    data = driverData,
                ),
            )
            val driverToken = userRepo.findById(booking.driverId)?.fcmToken
            val fcmSent = if (driverToken.isNullOrBlank()) {
                false
            } else {
                pushPort.sendToDevice(
                    fcmToken = driverToken,
                    title = "¡Pago CoDi recibido!",
                    body = "${booking.passengerName} pagó \$$amountStr MXN por su subtramo ($subKmStr km).",
                    data = driverData,
                )
            }
            wsSent || fcmSent
        }

        val passengerPushDeferred = async {
            val passengerData = mapOf(
                "eventType" to "PAYMENT_CONFIRMED_PASSENGER",
                "routeId" to booking.routeId.toString(),
                "bookingId" to booking.id.toString(),
                "amount" to amountStr,
            )
            val wsSent = realtimePort.sendNotificationToUser(
                userId = booking.passengerId,
                notification = RealtimeNotification(
                    eventType = "PAYMENT_CONFIRMED_PASSENGER",
                    title = "¡Pago CoDi confirmado!",
                    body = "Tu pago de \$$amountStr MXN fue recibido. ¡Buen viaje con ${booking.driverName}!",
                    routeId = booking.routeId,
                    bookingId = booking.id,
                    data = passengerData,
                ),
            )
            val passengerToken = userRepo.findById(booking.passengerId)?.fcmToken
            val fcmSent = if (passengerToken.isNullOrBlank()) {
                false
            } else {
                pushPort.sendToDevice(
                    fcmToken = passengerToken,
                    title = "¡Pago CoDi confirmado!",
                    body = "Tu pago de \$$amountStr MXN fue recibido. ¡Buen viaje con ${booking.driverName}!",
                    data = passengerData,
                )
            }
            wsSent || fcmSent
        }

        driverPushDeferred.await() to passengerPushDeferred.await()
    }
}
