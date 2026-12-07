package com.upchiapas.komonbe.infrastructure.inbound.http.routes

import com.upchiapas.komonbe.application.booking.CancelReservationUseCase
import com.upchiapas.komonbe.application.booking.CheckPaymentStatusUseCase
import com.upchiapas.komonbe.application.booking.CreateDriverCodiOrderUseCase
import com.upchiapas.komonbe.application.booking.CreateRefundQrUseCase
import com.upchiapas.komonbe.application.booking.GetPassengerBookingsUseCase
import com.upchiapas.komonbe.application.booking.PayBookingByCodiQrUseCase
import com.upchiapas.komonbe.application.booking.PayRefundByCodiQrUseCase
import com.upchiapas.komonbe.application.booking.ProcessCodiWebhookUseCase
import com.upchiapas.komonbe.application.booking.ReserveSeatUseCase
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CodiWebhookRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateBookingRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.PayCodiQrRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toCodiOrderResponse
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toPaymentStatusResponse
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.util.Locale

private val webhookJsonParser = Json { ignoreUnknownKeys = true }

/**
 * Registers JWT-authenticated sub-segment seat reservation and driver-side / passenger-scanner CoDi QR endpoints.
 */
fun Route.bookingProtectedRoutes(
    reserveSeat: ReserveSeatUseCase,
    cancelReservation: CancelReservationUseCase,
    getPassengerBookings: GetPassengerBookingsUseCase,
    createDriverCodiOrder: CreateDriverCodiOrderUseCase,
    createRefundQr: CreateRefundQrUseCase,
    checkPaymentStatus: CheckPaymentStatusUseCase,
    payBookingByCodiQr: PayBookingByCodiQrUseCase,
    payRefundByCodiQr: PayRefundByCodiQrUseCase,
) {
    route("/api/v1/bookings") {
        post {
            val request = call.receive<CreateBookingRequestDto>()
            val created = reserveSeat(
                passengerId = call.userId(),
                routeId = request.routeId,
                pickup = GeoPoint(request.pickupLat, request.pickupLng),
                dropoff = GeoPoint(request.dropoffLat, request.dropoffLng),
                pickupLabel = request.pickupLabel,
                dropoffLabel = request.dropoffLabel,
            )
            call.respond(HttpStatusCode.Created, created.toResponse())
        }

        get("/passenger/mine") {
            val bookings = getPassengerBookings(call.userId())
            call.respond(HttpStatusCode.OK, bookings.map { it.toResponse() })
        }

        patch("/{bookingId}/cancel") {
            val bookingId = call.requireIntPathParam("bookingId")
            val cancelled = cancelReservation(bookingId, call.userId())
            call.respond(HttpStatusCode.OK, cancelled.toResponse())
        }

        post("/{bookingId}/codi-order") {
            val bookingId = call.requireIntPathParam("bookingId")
            val result = createDriverCodiOrder(bookingId, call.userId())
            call.respond(HttpStatusCode.Created, result.toCodiOrderResponse())
        }

        post("/{bookingId}/refund-qr") {
            val bookingId = call.requireIntPathParam("bookingId")
            val result = createRefundQr(bookingId, call.userId())
            call.respond(HttpStatusCode.Created, result.toCodiOrderResponse())
        }

        post("/codi-pay") {
            val request = call.receive<PayCodiQrRequestDto>()
            val confirmation = payBookingByCodiQr.payFromPassengerScanner(
                passengerId = call.userId(),
                rawQrPayload = request.qrPayload,
            )
            call.respond(HttpStatusCode.OK, confirmation.toResponse())
        }

        post("/codi-refund") {
            val request = call.receive<PayCodiQrRequestDto>()
            val confirmation = payRefundByCodiQr.payFromDriverScanner(
                driverId = call.userId(),
                rawQrPayload = request.qrPayload,
            )
            call.respond(HttpStatusCode.OK, confirmation.toResponse())
        }

        get("/{bookingId}/payment-status") {
            val bookingId = call.requireIntPathParam("bookingId")
            val booking = checkPaymentStatus(bookingId, call.userId())
            call.respond(HttpStatusCode.OK, booking.toPaymentStatusResponse())
        }
    }
}

/**
 * Registers the public webhook endpoint invoked by api.pey AND the signed CoDi Sandbox checkout page
 * so scanning the QR from a passenger's camera or external phone opens a real confirmation flow.
 */
fun Route.paymentWebhookRoutes(
    processCodiWebhook: ProcessCodiWebhookUseCase,
    payBookingByCodiQr: PayBookingByCodiQrUseCase,
    payRefundByCodiQr: PayRefundByCodiQrUseCase,
) {
    route("/api/v1/payments") {
        post("/codi-webhook") {
            val rawBody = call.receiveText()
            val signature = call.request.headers["X-Pey-Signature"]
            val payload = try {
                webhookJsonParser.decodeFromString<CodiWebhookRequestDto>(rawBody)
            } catch (_: SerializationException) {
                throw ValidationException("Payload JSON de webhook CoDi inválido", code = "INVALID_WEBHOOK_PAYLOAD")
            }

            val confirmation = processCodiWebhook(
                rawBody = rawBody,
                signatureHeader = signature,
                codiReference = payload.codiReference,
                paymentStatus = payload.paymentStatus,
                providerTransactionId = payload.providerTransactionId,
            )
            call.respond(HttpStatusCode.OK, confirmation.toResponse())
        }
    }

    route("/sandbox/codi") {
        get("/pay") {
            val ref = call.request.queryParameters["ref"].orEmpty()
            val sig = call.request.queryParameters["sig"].orEmpty()
            val booking = payBookingByCodiQr.getSandboxBooking(ref, sig)
            call.respondText(
                text = renderSandboxCheckoutHtml(
                    ref = ref,
                    sig = sig,
                    driverName = booking.driverName,
                    passengerName = booking.passengerName,
                    subKm = booking.subDistanceKm(),
                    amountMxn = booking.amount,
                    isAlreadyPaid = booking.status == BookingStatus.PAID,
                ),
                contentType = ContentType.Text.Html,
            )
        }

        post("/pay") {
            val params = call.receiveParameters()
            val ref = params["ref"].orEmpty()
            val sig = params["sig"].orEmpty()
            val confirmation = payBookingByCodiQr.confirmFromSandboxWeb(ref, sig)
            call.respondText(
                text = renderSandboxCheckoutHtml(
                    ref = ref,
                    sig = sig,
                    driverName = "",
                    passengerName = confirmation.passengerName,
                    subKm = 0.0,
                    amountMxn = confirmation.amountPaid,
                    isAlreadyPaid = true,
                    justConfirmed = true,
                ),
                contentType = ContentType.Text.Html,
            )
        }

        get("/refund") {
            val ref = call.request.queryParameters["ref"].orEmpty()
            val sig = call.request.queryParameters["sig"].orEmpty()
            val booking = payRefundByCodiQr.getSandboxRefundBooking(ref, sig)
            call.respondText(
                text = renderSandboxCheckoutHtml(
                    ref = ref,
                    sig = sig,
                    driverName = booking.driverName,
                    passengerName = booking.passengerName,
                    subKm = booking.subDistanceKm(),
                    amountMxn = booking.amount,
                    isAlreadyPaid = booking.status == BookingStatus.REFUNDED,
                    isRefund = true,
                ),
                contentType = ContentType.Text.Html,
            )
        }

        post("/refund") {
            val params = call.receiveParameters()
            val ref = params["ref"].orEmpty()
            val sig = params["sig"].orEmpty()
            val confirmation = payRefundByCodiQr.confirmFromSandboxWeb(ref, sig)
            call.respondText(
                text = renderSandboxCheckoutHtml(
                    ref = ref,
                    sig = sig,
                    driverName = "",
                    passengerName = confirmation.passengerName,
                    subKm = 0.0,
                    amountMxn = confirmation.amountPaid,
                    isAlreadyPaid = true,
                    justConfirmed = true,
                    isRefund = true,
                ),
                contentType = ContentType.Text.Html,
            )
        }
    }
}

private fun String.escapeHtml(): String = buildString(length) {
    for (ch in this@escapeHtml) {
        when (ch) {
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '&' -> append("&amp;")
            '"' -> append("&quot;")
            '\'' -> append("&#39;")
            else -> append(ch)
        }
    }
}

private fun renderSandboxCheckoutHtml(
    ref: String,
    sig: String,
    driverName: String,
    passengerName: String,
    subKm: Double,
    amountMxn: Double,
    isAlreadyPaid: Boolean,
    justConfirmed: Boolean = false,
    isRefund: Boolean = false,
): String {
    val safeRef = ref.escapeHtml()
    val safeSig = sig.escapeHtml()
    val safeDriver = driverName.escapeHtml()
    val safePassenger = passengerName.escapeHtml()
    val formattedAmount = String.format(Locale.US, "%.2f", amountMxn)
    val formattedKm = String.format(Locale.US, "%.1f", subKm)
    val actionPath = if (isRefund) "/sandbox/codi/refund" else "/sandbox/codi/pay"

    val statusBlock = if (isAlreadyPaid) {
        val badgeText = if (isRefund) "REEMBOLSO CODI ACREDITADO" else "PAGO CODI ACREDITADO"
        val heading = if (isRefund) {
            if (justConfirmed) "¡Reembolso devuelto exitosamente!" else "Este reembolso CoDi ya fue devuelto"
        } else {
            if (justConfirmed) "¡Pago confirmado exitosamente!" else "Esta orden CoDi ya fue pagada"
        }
        val hintText = if (isRefund) {
            "El pasajero recibió su devolución y ya puedes cancelar la ruta si lo requieres."
        } else {
            "La pantalla del conductor y las notificaciones Push FCM se actualizaron automáticamente."
        }
        """
        <div class="paid-banner">
          <div class="badge-ok">$badgeText</div>
          <h2>$heading</h2>
          <p>Pasajero: <strong>$safePassenger</strong> · Monto: <strong>${'$'}$formattedAmount MXN</strong></p>
          <p class="hint">$hintText</p>
        </div>
        """.trimIndent()
    } else {
        val submitLabel = if (isRefund) {
            "Devolver ${'$'}$formattedAmount MXN al pasajero"
        } else {
            "Confirmar pago CoDi Sandbox (${'$'}$formattedAmount MXN)"
        }
        val hintText = if (isRefund) {
            "Al confirmar se devuelve la aportación al pasajero y se notifica en tiempo real."
        } else {
            "Al confirmar se ejecuta el webhook CoDi firmado y se notifica al conductor en tiempo real."
        }
        """
        <div class="details">
          <div><span>Conductor:</span><strong>$safeDriver</strong></div>
          <div><span>Pasajero:</span><strong>$safePassenger</strong></div>
          <div><span>Subtramo:</span><strong>$formattedKm km</strong></div>
          <div><span>Comisión CoDi:</span><strong>${'$'}0.00 MXN (0%)</strong></div>
        </div>
        <form method="post" action="$actionPath">
          <input type="hidden" name="ref" value="$safeRef" />
          <input type="hidden" name="sig" value="$safeSig" />
          <button type="submit" class="pay-btn">$submitLabel</button>
        </form>
        <p class="hint">$hintText</p>
        """.trimIndent()
    }

    return """
        <!DOCTYPE html>
        <html lang="es">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
          <title>CoDi Sandbox · KomonBe</title>
          <style>
            body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #F5F7FC; color: #111827; margin: 0; padding: 20px; display: flex; justify-content: center; }
            .card { max-width: 420px; width: 100%; background: #FFFFFF; border-radius: 20px; border: 1px solid #D8DFEE; padding: 24px; box-shadow: 0 12px 30px rgba(55,48,163,0.08); }
            .brand { display: inline-block; background: #3730A3; color: #FFF; font-weight: 700; font-size: 13px; padding: 5px 12px; border-radius: 999px; margin-bottom: 12px; }
            .amount { font-size: 34px; font-weight: 800; color: #3730A3; margin: 8px 0 4px; }
            .ref { font-size: 12px; color: #4B5563; word-break: break-all; margin-bottom: 18px; }
            .details { background: #F8FAFC; border: 1px solid #E2E8F0; border-radius: 14px; padding: 14px; margin-bottom: 18px; }
            .details div { display: flex; justify-content: space-between; margin: 6px 0; font-size: 14px; }
            .pay-btn { width: 100%; background: #0F766E; color: #FFF; border: none; border-radius: 14px; padding: 16px; font-size: 16px; font-weight: 700; cursor: pointer; }
            .paid-banner { background: #CCFBF1; color: #115E59; border-radius: 16px; padding: 18px; text-align: center; }
            .badge-ok { display: inline-block; background: #0F766E; color: #FFF; font-size: 11px; font-weight: 700; padding: 4px 10px; border-radius: 999px; margin-bottom: 8px; }
            .hint { font-size: 12px; color: #4B5563; margin-top: 12px; text-align: center; }
          </style>
        </head>
        <body>
          <main class="card">
            <div class="brand">KomonBe · Pasarela CoDi Sandbox</div>
            <div class="amount">${'$'}$formattedAmount MXN</div>
            <div class="ref">Referencia: $safeRef</div>
            $statusBlock
          </main>
        </body>
        </html>
    """.trimIndent()
}
