package com.upchiapas.komonbe.infrastructure.inbound.http

import com.upchiapas.komonbe.infrastructure.inbound.http.dto.AuthResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.BookingConfirmationDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.BookingDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CodiOrderResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.ContactMessageResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateBookingRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateContactMessageRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateRouteRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.DeviceRegistrationResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.DriverRouteWithBookingsDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.ErrorResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.HealthResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.PayCodiQrRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.PaymentStatusResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterDeviceRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterVehicleRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RoutePreviewRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RoutePreviewResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RouteSearchResultDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.TripRouteResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UnregisterDeviceResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UpdateFcmTokenRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UpdateRouteStatusRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UserProfileResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.WaypointDto
import com.upchiapas.komonbe.module
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.parameters
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class EndToEndKtorApiTest {

    private fun testConfig() = MapApplicationConfig(
        "storage.mode" to "memory",
        "database.url" to "jdbc:postgresql://localhost:5432/komonbe",
        "database.user" to "komonbe_user",
        "database.password" to "komonbe_dev_pass",
        "jwt.secret" to "test_jwt_secret_minimum_32_characters_long_12345",
        "jwt.issuer" to "komonbe-api",
        "jwt.audience" to "komonbe-users",
        "jwt.realm" to "KomonBe",
        "jwt.expiresInMs" to "86400000",
        "external.peyBaseUrl" to "https://sandbox.api.pey",
        "external.peyApiKey" to "",
        "external.peyWebhookSecret" to "",
        "external.googleMapsServerKey" to "",
        "external.publicBaseUrl" to "http://localhost:8080",
        "external.firebaseCredentialsPath" to "./non-existent-firebase.json",
    )

    @Test
    fun `should execute full KomonBe MVP lifecycle end to end through HTTP routes`() = testApplication {
        environment {
            config = testConfig()
        }
        application {
            module()
        }

        val http = createClient {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
        }

        // 1. Health check
        val healthResp = http.get("/health")
        assertEquals(HttpStatusCode.OK, healthResp.status)
        val health = healthResp.body<HealthResponseDto>()
        assertEquals("UP", health.status)
        assertEquals("memory", health.storageMode)
        assertEquals(false, health.webSocketEnabled)

        // 2. Unauthorized access blocked cleanly with ErrorResponseDto
        val unauthResp = http.get("/api/v1/users/me")
        assertEquals(HttpStatusCode.Unauthorized, unauthResp.status)
        assertEquals("UNAUTHORIZED", unauthResp.body<ErrorResponseDto>().code)

        // 3. Register driver with standard Gmail address
        val driverRegResp = http.post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                RegisterRequestDto(
                    fullName = "Emmanuel Urbina",
                    email = "emmanuel.conductor@gmail.com",
                    password = "Password123!",
                    role = "DRIVER",
                    vehicle = RegisterVehicleRequestDto("Nissan", "Versa", "DSK-892-A", 4),
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, driverRegResp.status)
        val driverAuth = driverRegResp.body<AuthResponseDto>()
        val driverToken = driverAuth.accessToken

        // 4. Register passenger with any global email
        val passengerRegResp = http.post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                RegisterRequestDto(
                    fullName = "Ana López",
                    email = "ana.pasajero@hotmail.com",
                    password = "Password123!",
                    role = "PASSENGER",
                    vehicle = null,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, passengerRegResp.status)
        val passengerToken = passengerRegResp.body<AuthResponseDto>().accessToken

        // 5. Register FCM tokens for both devices
        assertEquals(
            HttpStatusCode.OK,
            http.put("/api/v1/users/fcm-token") {
                header(HttpHeaders.Authorization, "Bearer $driverToken")
                contentType(ContentType.Application.Json)
                setBody(UpdateFcmTokenRequestDto("fcm_driver_device_token_123456"))
            }.status,
        )
        assertEquals(
            HttpStatusCode.OK,
            http.put("/api/v1/users/fcm-token") {
                header(HttpHeaders.Authorization, "Bearer $passengerToken")
                contentType(ContentType.Application.Json)
                setBody(UpdateFcmTokenRequestDto("fcm_passenger_device_token_654321"))
            }.status,
        )

        // 6. Verify driver & passenger profile endpoints
        val profile = http.get("/api/v1/users/me") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
        }.body<UserProfileResponseDto>()
        assertEquals("emmanuel.conductor@gmail.com", profile.email)
        assertEquals("DSK-892-A", profile.vehicle?.plates)

        // 7. Route preview (driver succeeds, passenger returns 403)
        val previewForbidden = http.post("/api/v1/routes/preview") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            contentType(ContentType.Application.Json)
            setBody(RoutePreviewRequestDto(16.7528, -93.1167, 16.6156, -93.0912))
        }
        assertEquals(HttpStatusCode.Forbidden, previewForbidden.status)

        val previewResp = http.post("/api/v1/routes/preview") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(RoutePreviewRequestDto(16.7528, -93.1167, 16.6156, -93.0912))
        }
        assertEquals(HttpStatusCode.OK, previewResp.status)
        val preview = previewResp.body<RoutePreviewResponseDto>()
        assertTrue(preview.distanceMeters > 10_000)

        // 8. Publish route (Parque Central Tuxtla -> Suchiapa Centro) departing in 1 hour
        val departure = Instant.now().plusSeconds(3600)
        val publishResp = http.post("/api/v1/routes") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateRouteRequestDto(
                    originName = "Parque Central, Tuxtla Gutiérrez",
                    destinationName = "Suchiapa Centro, Chiapas",
                    originLat = 16.7528,
                    originLng = -93.1167,
                    destinationLat = 16.6156,
                    destinationLng = -93.0912,
                    departureTime = departure.toString(),
                    availableSeats = 4,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, publishResp.status)
        val publishedRoute = publishResp.body<TripRouteResponseDto>()
        assertEquals("ACTIVE", publishedRoute.status)
        assertEquals(4, publishedRoute.availableSeats)

        // 9. Passenger searches compatible intermediate sub-segment (~middle of route)
        val searchResp = http.get("/api/v1/routes/search") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            parameter("originLat", 16.7300)
            parameter("originLng", -93.1125)
            parameter("destLat", 16.6500)
            parameter("destLng", -93.0975)
            parameter("desiredArrivalTime", departure.plusSeconds(3600).toString())
            parameter("maxWalkMeters", 1000)
            parameter("seats", 1)
        }
        assertEquals(HttpStatusCode.OK, searchResp.status)
        val matches = searchResp.body<List<RouteSearchResultDto>>()
        assertEquals(1, matches.size)
        val match = matches.first()
        assertTrue(match.subDistanceKm < publishedRoute.distanceKm)
        assertTrue(match.totalSeatPrice < publishedRoute.fullRouteSeatPrice)

        // Opposite direction search should return empty list
        val reverseSearch = http.get("/api/v1/routes/search") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            parameter("originLat", 16.6500)
            parameter("originLng", -93.0975)
            parameter("destLat", 16.7300)
            parameter("destLng", -93.1125)
            parameter("desiredArrivalTime", departure.plusSeconds(3600).toString())
            parameter("maxWalkMeters", 1000)
        }.body<List<RouteSearchResultDto>>()
        assertTrue(reverseSearch.isEmpty())

        // 10. Passenger reserves sub-segment without prepayment -> RESERVED, availableSeats becomes 3
        val bookingResp = http.post("/api/v1/bookings") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateBookingRequestDto(
                    routeId = publishedRoute.id,
                    pickupLat = match.pickupLat,
                    pickupLng = match.pickupLng,
                    dropoffLat = match.dropoffLat,
                    dropoffLng = match.dropoffLng,
                    pickupLabel = "5a Norte / Plaza Américas",
                    dropoffLabel = "Libramiento Sur / Terán",
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, bookingResp.status)
        val firstBooking = bookingResp.body<BookingDto>()
        assertEquals("RESERVED", firstBooking.status)

        // Cancel & verify seat restoration, then book again
        val cancelResp = http.patch("/api/v1/bookings/${firstBooking.bookingId}/cancel") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
        }
        assertEquals(HttpStatusCode.OK, cancelResp.status)
        assertEquals("CANCELLED", cancelResp.body<BookingDto>().status)

        val rebookResp = http.post("/api/v1/bookings") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateBookingRequestDto(
                    routeId = publishedRoute.id,
                    pickupLat = match.pickupLat,
                    pickupLng = match.pickupLng,
                    dropoffLat = match.dropoffLat,
                    dropoffLng = match.dropoffLng,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, rebookResp.status)
        val activeBooking = rebookResp.body<BookingDto>()

        // 11. Driver lists active routes and cannot start IN_PROGRESS before passenger pays CoDi
        val driverActive = http.get("/api/v1/routes/driver/active") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
        }.body<List<DriverRouteWithBookingsDto>>()
        assertEquals(1, driverActive.size)
        assertEquals(3, driverActive.first().route.availableSeats)
        assertEquals(1, driverActive.first().passengers.size)
        assertEquals(activeBooking.bookingId, driverActive.first().passengers.first().bookingId)
        assertEquals("RESERVED", driverActive.first().passengers.first().status)

        val blockedStartBeforeOrder = http.patch("/api/v1/routes/${publishedRoute.id}/status") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(UpdateRouteStatusRequestDto("IN_PROGRESS"))
        }
        assertEquals(HttpStatusCode.Conflict, blockedStartBeforeOrder.status)

        // 12. Driver generates CoDi QR on Driver's phone before starting trip
        val codiOrderResp = http.post("/api/v1/bookings/${activeBooking.bookingId}/codi-order") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
        }
        assertEquals(HttpStatusCode.Created, codiOrderResp.status)
        val codiOrder = codiOrderResp.body<CodiOrderResponseDto>()
        assertEquals("PENDING_PAYMENT", codiOrder.status)
        assertEquals("api.pey", codiOrder.paymentProvider)

        val blockedStartPending = http.patch("/api/v1/routes/${publishedRoute.id}/status") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(UpdateRouteStatusRequestDto("IN_PROGRESS"))
        }
        assertEquals(HttpStatusCode.Conflict, blockedStartPending.status)

        // 13. On-demand payment status check before webhook
        val pendingStatus = http.get("/api/v1/bookings/${activeBooking.bookingId}/payment-status") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
        }.body<PaymentStatusResponseDto>()
        assertEquals("PENDING_PAYMENT", pendingStatus.status)

        // 14. Webhook settles CoDi charge & notifies BOTH driver and passenger
        val webhookResp = http.post("/api/v1/payments/codi-webhook") {
            contentType(ContentType.Application.Json)
            setBody("""{"codiReference":"${codiOrder.codiReference}","paymentStatus":"PAID","providerTransactionId":"PEY_TX_881"}""")
        }
        assertEquals(HttpStatusCode.OK, webhookResp.status)
        val confirmation = webhookResp.body<BookingConfirmationDto>()
        assertEquals("PAID", confirmation.status)
        assertTrue(confirmation.driverNotified)
        assertTrue(confirmation.passengerNotified)

        // 15. Verify final PAID status via manual check, passenger bookings list, and trip start now succeeds
        val startResp = http.patch("/api/v1/routes/${publishedRoute.id}/status") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(UpdateRouteStatusRequestDto("IN_PROGRESS"))
        }
        assertEquals(HttpStatusCode.OK, startResp.status)
        assertEquals("IN_PROGRESS", startResp.body<TripRouteResponseDto>().status)
        val paidStatus = http.get("/api/v1/bookings/${activeBooking.bookingId}/payment-status") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
        }.body<PaymentStatusResponseDto>()
        assertEquals("PAID", paidStatus.status)

        val myBookings = http.get("/api/v1/bookings/passenger/mine") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
        }.body<List<BookingDto>>()
        assertTrue(myBookings.any { it.bookingId == activeBooking.bookingId && it.status == "PAID" })

        // 16. Register & unregister push device via /api/v1/devices
        val deviceRegResp = http.post("/api/v1/devices") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            contentType(ContentType.Application.Json)
            setBody(RegisterDeviceRequestDto(deviceToken = "fcm_device_abc_123", platform = "ANDROID", deviceName = "Pixel 8"))
        }
        assertEquals(HttpStatusCode.Created, deviceRegResp.status)
        assertTrue(deviceRegResp.body<DeviceRegistrationResponseDto>().active)

        val deviceDelResp = http.delete("/api/v1/devices") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
        }
        assertEquals(HttpStatusCode.OK, deviceDelResp.status)
        assertTrue(deviceDelResp.body<UnregisterDeviceResponseDto>().unregistered)

        // 17. Contáctame public & authenticated endpoints
        val contactResp = http.post("/api/v1/contact") {
            contentType(ContentType.Application.Json)
            setBody(
                CreateContactMessageRequestDto(
                    name = "Ana López",
                    email = "ana.pasajero@hotmail.com",
                    subject = "Duda sobre pago CoDi",
                    message = "Necesito confirmar que el QR CoDi tiene cero comisiones.",
                    category = "SOPORTE",
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, contactResp.status)
        val createdTicket = contactResp.body<ContactMessageResponseDto>()
        assertEquals("SOPORTE", createdTicket.category)

        // 18. In-app Passenger QR scan CoDi sandbox settlement (end-to-end on a second booking)
        val secondRouteResp = http.post("/api/v1/routes") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateRouteRequestDto(
                    originName = "Parque Central",
                    destinationName = "Suchiapa",
                    originLat = 16.7538,
                    originLng = -93.1160,
                    destinationLat = 16.6250,
                    destinationLng = -93.1000,
                    departureTime = Instant.now().plusSeconds(14400).toString(),
                    availableSeats = 2,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, secondRouteResp.status)
        val secondRoute = secondRouteResp.body<TripRouteResponseDto>()

        // Role check: passenger cannot DELETE driver route (403 Forbidden)
        val forbiddenDelete = http.delete("/api/v1/routes/${secondRoute.id}") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
        }
        assertEquals(HttpStatusCode.Forbidden, forbiddenDelete.status)

        val secondBooking = http.post("/api/v1/bookings") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateBookingRequestDto(
                    routeId = secondRoute.id,
                    pickupLat = match.pickupLat,
                    pickupLng = match.pickupLng,
                    dropoffLat = match.dropoffLat,
                    dropoffLng = match.dropoffLng,
                ),
            )
        }.body<BookingDto>()

        val secondOrder = http.post("/api/v1/bookings/${secondBooking.bookingId}/codi-order") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
        }.body<CodiOrderResponseDto>()
        assertTrue(secondOrder.qrPayload.contains("/sandbox/codi/pay?ref="))

        // Sandbox checkout page renders cleanly on GET
        val htmlPage = http.get(secondOrder.qrPayload.removePrefix("http://localhost:8080"))
        assertEquals(HttpStatusCode.OK, htmlPage.status)
        assertTrue(htmlPage.bodyAsText().contains(secondOrder.codiReference))

        // Passenger scans QR in-app and settles via POST /api/v1/bookings/codi-pay
        val scanPayResp = http.post("/api/v1/bookings/codi-pay") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            contentType(ContentType.Application.Json)
            setBody(PayCodiQrRequestDto(qrPayload = secondOrder.qrPayload))
        }
        assertEquals(HttpStatusCode.OK, scanPayResp.status)
        assertEquals("PAID", scanPayResp.body<BookingConfirmationDto>().status)

        // 19. Phone camera web checkout POST /sandbox/codi/pay settles a third booking (second passenger) & rejects invalid sig
        val passenger2Token = http.post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                RegisterRequestDto(
                    fullName = "Carlos Pasajero",
                    email = "carlos.pasajero2@gmail.com",
                    password = "Password123!",
                    role = "PASSENGER",
                ),
            )
        }.body<AuthResponseDto>().accessToken

        val thirdBooking = http.post("/api/v1/bookings") {
            header(HttpHeaders.Authorization, "Bearer $passenger2Token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateBookingRequestDto(
                    routeId = secondRoute.id,
                    pickupLat = match.pickupLat,
                    pickupLng = match.pickupLng,
                    dropoffLat = match.dropoffLat,
                    dropoffLng = match.dropoffLng,
                ),
            )
        }.body<BookingDto>()
        val thirdOrder = http.post("/api/v1/bookings/${thirdBooking.bookingId}/codi-order") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
        }.body<CodiOrderResponseDto>()
        val queryString = thirdOrder.qrPayload.substringAfter("?")
        val paramsMap = queryString.split("&").associate {
            val idx = it.indexOf('=')
            it.substring(0, idx) to it.substring(idx + 1)
        }
        val forgedWebPost = http.submitForm(
            url = "/sandbox/codi/pay",
            formParameters = parameters {
                append("ref", paramsMap.getValue("ref"))
                append("sig", "tampered_signature")
            },
        )
        assertEquals(HttpStatusCode.Unauthorized, forgedWebPost.status)

        val validWebPost = http.submitForm(
            url = "/sandbox/codi/pay",
            formParameters = parameters {
                append("ref", paramsMap.getValue("ref"))
                append("sig", paramsMap.getValue("sig"))
            },
        )
        assertEquals(HttpStatusCode.OK, validWebPost.status)
        assertTrue(validWebPost.bodyAsText().contains("PAGO CODI ACREDITADO"))

        // 20. Driver route preview & creation with intermediate waypoint (A..Z) extends street path/distance
        val detourPreviewResp = http.post("/api/v1/routes/preview") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(
                RoutePreviewRequestDto(
                    originLat = 16.7528,
                    originLng = -93.1167,
                    destinationLat = 16.6156,
                    destinationLng = -93.0912,
                    waypoints = listOf(WaypointDto(16.7100, -93.1550)),
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, detourPreviewResp.status)
        val detourPreview = detourPreviewResp.body<RoutePreviewResponseDto>()
        assertTrue(detourPreview.distanceMeters > preview.distanceMeters)

        val detourRouteResp = http.post("/api/v1/routes") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateRouteRequestDto(
                    originName = "Parque Central",
                    destinationName = "Suchiapa con desvío",
                    originLat = 16.7528,
                    originLng = -93.1167,
                    destinationLat = 16.6156,
                    destinationLng = -93.0912,
                    waypoints = listOf(WaypointDto(16.7100, -93.1550)),
                    departureTime = Instant.now().plusSeconds(18000).toString(),
                    availableSeats = 3,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, detourRouteResp.status)
        val detourRoute = detourRouteResp.body<TripRouteResponseDto>()
        assertTrue(detourRoute.distanceKm * 1000 > preview.distanceMeters)

        // 21. Paid passenger prevents blind route cancellation until driver pays passenger's refund QR
        val paidCancelBooking = http.post("/api/v1/bookings") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateBookingRequestDto(
                    routeId = detourRoute.id,
                    pickupLat = 16.7528,
                    pickupLng = -93.1167,
                    dropoffLat = 16.6156,
                    dropoffLng = -93.0912,
                ),
            )
        }.body<BookingDto>()
        val paidOrder = http.post("/api/v1/bookings/${paidCancelBooking.bookingId}/codi-order") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
        }.body<CodiOrderResponseDto>()
        val payOk = http.post("/api/v1/bookings/codi-pay") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            contentType(ContentType.Application.Json)
            setBody(PayCodiQrRequestDto(qrPayload = paidOrder.qrPayload))
        }
        assertEquals(HttpStatusCode.OK, payOk.status)

        // Attempt cancel before refund -> 409 Conflict
        val blockedCancel = http.patch("/api/v1/routes/${detourRoute.id}/status") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(UpdateRouteStatusRequestDto("CANCELLED"))
        }
        assertEquals(HttpStatusCode.Conflict, blockedCancel.status)
        assertTrue(blockedCancel.bodyAsText().contains("PAID_BOOKINGS_REQUIRE_REFUND"))

        // Driver requests route refunds -> passenger receives REFUND_PENDING + refundQrPayload
        val reqRefundsResp = http.post("/api/v1/routes/${detourRoute.id}/request-refunds") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
        }
        assertEquals(HttpStatusCode.OK, reqRefundsResp.status)

        val refundQrResp = http.post("/api/v1/bookings/${paidCancelBooking.bookingId}/refund-qr") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
        }
        assertEquals(HttpStatusCode.Created, refundQrResp.status)
        val refundOrder = refundQrResp.body<CodiOrderResponseDto>()
        assertTrue(refundOrder.codiReference.startsWith("RMB-"))
        assertEquals("REFUND_PENDING", refundOrder.status)

        // Driver pays passenger's refund QR -> REFUNDED
        val refundPayResp = http.post("/api/v1/bookings/codi-refund") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(PayCodiQrRequestDto(qrPayload = refundOrder.qrPayload))
        }
        assertEquals(HttpStatusCode.OK, refundPayResp.status)
        assertEquals("REFUNDED", refundPayResp.body<BookingConfirmationDto>().status)

        // Now driver can cancel the route -> 200 CANCELLED
        val allowedCancel = http.patch("/api/v1/routes/${detourRoute.id}/status") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(UpdateRouteStatusRequestDto("CANCELLED"))
        }
        assertEquals(HttpStatusCode.OK, allowedCancel.status)
        assertEquals("CANCELLED", allowedCancel.body<TripRouteResponseDto>().status)
    }
}
