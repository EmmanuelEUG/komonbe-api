package com.upchiapas.komonbe.infrastructure.inbound.http

import com.upchiapas.komonbe.application.realtime.BroadcastDriverLocationUseCase
import com.upchiapas.komonbe.application.realtime.GetLiveRouteLocationUseCase
import com.upchiapas.komonbe.config.configureWebSockets
import com.upchiapas.komonbe.domain.model.RealtimeNotification
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.AuthResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.BookingDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CodiOrderResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateBookingRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateRouteRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.HealthResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.IncomingWsFrameDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.LiveLocationResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.OutgoingWsFrameDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.PayCodiQrRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterVehicleRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.TripRouteResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UpdateRouteStatusRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.routes.realtimeRoutes
import com.upchiapas.komonbe.infrastructure.outbound.realtime.KtorWebSocketHub
import com.upchiapas.komonbe.module
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.auth.authenticate
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.koin.ktor.ext.inject
import java.time.Instant

/**
 * Verifies both that production `module()` keeps WebSockets disabled ("por implementar")
 * AND that the decoupled WebSocket hub/routes still pass contract checks when mounted in isolation.
 */
class RealtimeWebSocketTest {

    private val wsJson = Json { ignoreUnknownKeys = true }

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
    fun `production module keeps WebSockets decoupled as por implementar`() = testApplication {
        environment { config = testConfig() }
        application { module() }

        val client = createClient {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            install(WebSockets)
        }

        val health = client.get("/health").body<HealthResponseDto>()
        assertFalse(health.webSocketEnabled, "webSocketEnabled must be false while Firebase handles push & live GPS")

        val driverToken = client.post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                RegisterRequestDto(
                    fullName = "Conductor Desacoplado",
                    email = "decoupled.drv@gmail.com",
                    password = "Password123!",
                    role = "DRIVER",
                    vehicle = RegisterVehicleRequestDto("Nissan", "Versa", "DSK-111-A", 4),
                ),
            )
        }.body<AuthResponseDto>().accessToken

        // WebSocket endpoint and live-location route are unmounted in production module()
        assertThrows<Throwable> {
            val session = client.webSocketSession("/ws/komonbe") {
                header(HttpHeaders.Authorization, "Bearer $driverToken")
            }
            session.close()
        }

        val liveSnapResp = client.get("/api/v1/routes/1/live-location") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
        }
        assertEquals(HttpStatusCode.NotFound, liveSnapResp.status)
    }

    @Test
    fun `preserved por implementar WebSocket module still works when mounted in isolation`() = testApplication {
        environment { config = testConfig() }
        lateinit var decoupledHub: KtorWebSocketHub
        application {
            module()
            configureWebSockets()
            decoupledHub = KtorWebSocketHub()
            val routeRepo by inject<RouteRepositoryPort>()
            val bookingRepo by inject<BookingRepositoryPort>()
            routing {
                authenticate("auth-jwt") {
                    realtimeRoutes(
                        webSocketHub = decoupledHub,
                        broadcastLocation = BroadcastDriverLocationUseCase(routeRepo, bookingRepo, decoupledHub),
                        getLiveLocation = GetLiveRouteLocationUseCase(routeRepo, bookingRepo, decoupledHub),
                    )
                }
            }
        }

        val client = createClient {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
            install(WebSockets)
        }

        assertThrows<Throwable> {
            val unauthSession = client.webSocketSession("/ws/komonbe")
            unauthSession.close()
        }

        val driverAuth = client.post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                RegisterRequestDto(
                    fullName = "Luis Conductor",
                    email = "luis.ws@gmail.com",
                    password = "Password123!",
                    role = "DRIVER",
                    vehicle = RegisterVehicleRequestDto("Nissan", "Versa 2023", "DSK-777-A", 4),
                ),
            )
        }.body<AuthResponseDto>()

        val passengerAuth = client.post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                RegisterRequestDto(
                    fullName = "Ana Pasajera",
                    email = "ana.ws@gmail.com",
                    password = "Password123!",
                    role = "PASSENGER",
                ),
            )
        }.body<AuthResponseDto>()

        val outsiderAuth = client.post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                RegisterRequestDto(
                    fullName = "Mario Externo",
                    email = "mario.ws@gmail.com",
                    password = "Password123!",
                    role = "PASSENGER",
                ),
            )
        }.body<AuthResponseDto>()

        val driverToken = driverAuth.accessToken
        val passengerToken = passengerAuth.accessToken
        val outsiderToken = outsiderAuth.accessToken

        val route = client.post("/api/v1/routes") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateRouteRequestDto(
                    originName = "Parque Central",
                    destinationName = "Suchiapa Centro",
                    originLat = 16.7528,
                    originLng = -93.1167,
                    destinationLat = 16.6156,
                    destinationLng = -93.0912,
                    departureTime = Instant.now().plusSeconds(3600).toString(),
                    availableSeats = 3,
                ),
            )
        }.body<TripRouteResponseDto>()

        val bookingResp = client.post("/api/v1/bookings") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            contentType(ContentType.Application.Json)
            setBody(
                CreateBookingRequestDto(
                    routeId = route.id,
                    pickupLat = 16.7300,
                    pickupLng = -93.1125,
                    dropoffLat = 16.6500,
                    dropoffLng = -93.0975,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, bookingResp.status)
        val booking = bookingResp.body<BookingDto>()
        val codiOrder = client.post("/api/v1/bookings/${booking.bookingId}/codi-order") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
        }.body<CodiOrderResponseDto>()
        val payResp = client.post("/api/v1/bookings/codi-pay") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
            contentType(ContentType.Application.Json)
            setBody(PayCodiQrRequestDto(qrPayload = codiOrder.qrPayload))
        }
        assertEquals(HttpStatusCode.OK, payResp.status)

        val driverWs = client.webSocketSession("/ws/komonbe") {
            header(HttpHeaders.Authorization, "Bearer $driverToken")
        }
        val passengerWs = client.webSocketSession("/ws/komonbe") {
            header(HttpHeaders.Authorization, "Bearer $passengerToken")
        }
        val outsiderWs = client.webSocketSession("/ws/komonbe") {
            header(HttpHeaders.Authorization, "Bearer $outsiderToken")
        }

        try {
            val drvConnected = wsJson.decodeFromString<OutgoingWsFrameDto>(
                (withTimeout(3000) { driverWs.incoming.receive() } as Frame.Text).readText(),
            )
            assertEquals("CONNECTED", drvConnected.type)

            val paxConnected = wsJson.decodeFromString<OutgoingWsFrameDto>(
                (withTimeout(3000) { passengerWs.incoming.receive() } as Frame.Text).readText(),
            )
            assertEquals("CONNECTED", paxConnected.type)
            outsiderWs.incoming.receive()

            driverWs.send(Frame.Text(wsJson.encodeToString(IncomingWsFrameDto(type = "PING"))))
            val pong = wsJson.decodeFromString<OutgoingWsFrameDto>(
                (withTimeout(3000) { driverWs.incoming.receive() } as Frame.Text).readText(),
            )
            assertEquals("PONG", pong.type)

            // Route still ACTIVE -> rejects GPS_LOCATION_UPDATE
            driverWs.send(
                Frame.Text(
                    wsJson.encodeToString(
                        IncomingWsFrameDto(
                            type = "GPS_LOCATION_UPDATE",
                            routeId = route.id,
                            lat = 16.7481,
                            lng = -93.1140,
                        ),
                    ),
                ),
            )
            val statusErr = wsJson.decodeFromString<OutgoingWsFrameDto>(
                (withTimeout(3000) { driverWs.incoming.receive() } as Frame.Text).readText(),
            )
            assertEquals("INVALID_ROUTE_STATUS", statusErr.code)

            // Hub delivers notifications when explicitly invoked directly
            val sent = decoupledHub.sendNotificationToUser(
                userId = passengerAuth.user.id,
                notification = RealtimeNotification(
                    eventType = "TRIP_STARTED",
                    title = "Viaje iniciado",
                    body = "En camino",
                    routeId = route.id,
                ),
            )
            assertTrue(sent)
            val notifFrame = wsJson.decodeFromString<OutgoingWsFrameDto>(
                (withTimeout(3000) { passengerWs.incoming.receive() } as Frame.Text).readText(),
            )
            assertEquals("NOTIFICATION_EVENT", notifFrame.type)

            // Transition to IN_PROGRESS and verify live GPS broadcast + REST snapshot
            val startResp = client.patch("/api/v1/routes/${route.id}/status") {
                header(HttpHeaders.Authorization, "Bearer $driverToken")
                contentType(ContentType.Application.Json)
                setBody(UpdateRouteStatusRequestDto("IN_PROGRESS"))
            }
            assertEquals(HttpStatusCode.OK, startResp.status)

            driverWs.send(
                Frame.Text(
                    wsJson.encodeToString(
                        IncomingWsFrameDto(
                            type = "GPS_LOCATION_UPDATE",
                            routeId = route.id,
                            lat = 16.7155,
                            lng = -93.1099,
                            speedKmh = 42.5,
                            heading = 160.0,
                        ),
                    ),
                ),
            )
            val gpsBroadcast = wsJson.decodeFromString<OutgoingWsFrameDto>(
                (withTimeout(3000) { passengerWs.incoming.receive() } as Frame.Text).readText(),
            )
            assertEquals("GPS_LOCATION_BROADCAST", gpsBroadcast.type)
            assertEquals(16.7155, gpsBroadcast.lat!!, 1e-5)
            assertTrue(outsiderWs.incoming.tryReceive().isFailure)

            val liveSnapResp = client.get("/api/v1/routes/${route.id}/live-location") {
                header(HttpHeaders.Authorization, "Bearer $passengerToken")
            }
            assertEquals(HttpStatusCode.OK, liveSnapResp.status)
            assertEquals(16.7155, liveSnapResp.body<LiveLocationResponseDto>().lat, 1e-5)

            val outsiderSnapResp = client.get("/api/v1/routes/${route.id}/live-location") {
                header(HttpHeaders.Authorization, "Bearer $outsiderToken")
            }
            assertEquals(HttpStatusCode.Forbidden, outsiderSnapResp.status)

            decoupledHub.clearRouteLocation(route.id)
            val clearedResp = client.get("/api/v1/routes/${route.id}/live-location") {
                header(HttpHeaders.Authorization, "Bearer $passengerToken")
            }
            assertEquals(HttpStatusCode.NotFound, clearedResp.status)
        } finally {
            driverWs.close()
            passengerWs.close()
            outsiderWs.close()
        }
    }
}
