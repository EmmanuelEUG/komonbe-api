package com.upchiapas.komonbe.infrastructure.inbound.http.routes

import com.upchiapas.komonbe.application.booking.CancelReservationUseCase
import com.upchiapas.komonbe.application.booking.CheckPaymentStatusUseCase
import com.upchiapas.komonbe.application.booking.CreateDriverCodiOrderUseCase
import com.upchiapas.komonbe.application.booking.GetPassengerBookingsUseCase
import com.upchiapas.komonbe.application.booking.ProcessCodiWebhookUseCase
import com.upchiapas.komonbe.application.booking.ReserveSeatUseCase
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CodiWebhookRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateBookingRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toCodiOrderResponse
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toPaymentStatusResponse
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private val webhookJsonParser = Json { ignoreUnknownKeys = true }

/**
 * Registers JWT-authenticated sub-segment seat reservation and driver-side CoDi QR endpoints.
 */
fun Route.bookingProtectedRoutes(
    reserveSeat: ReserveSeatUseCase,
    cancelReservation: CancelReservationUseCase,
    getPassengerBookings: GetPassengerBookingsUseCase,
    createDriverCodiOrder: CreateDriverCodiOrderUseCase,
    checkPaymentStatus: CheckPaymentStatusUseCase,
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

        get("/{bookingId}/payment-status") {
            val bookingId = call.requireIntPathParam("bookingId")
            val booking = checkPaymentStatus(bookingId, call.userId())
            call.respond(HttpStatusCode.OK, booking.toPaymentStatusResponse())
        }
    }
}

/**
 * Registers the public webhook endpoint invoked by api.pey upon CoDi payment settlement.
 */
fun Route.paymentWebhookRoutes(
    processCodiWebhook: ProcessCodiWebhookUseCase,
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
}
