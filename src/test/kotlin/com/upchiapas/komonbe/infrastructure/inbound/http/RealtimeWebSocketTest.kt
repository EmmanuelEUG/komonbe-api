package com.upchiapas.komonbe.infrastructure.inbound.http

import com.upchiapas.komonbe.infrastructure.inbound.http.dto.AuthResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateBookingRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateRouteRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.IncomingWsFrameDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.LiveLocationResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.OutgoingWsFrameDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterVehicleRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.TripRouteResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UpdateRouteStatusRequestDto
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
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant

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
    fun `should deliver real-time WebSocket notifications and broadcast live driver GPS to booked passenger`() =
        testApplication {
            environment { config = testConfig() }
            application { module() }

            val client = createClient {
                install(ContentNegotiation) {
                    json(Json { ignoreUnknownKeys = true })
                }
                install(WebSockets)
            }

            // 1. Reject unauthenticated WebSocket upgrade
            assertThrows<Throwable> {
                val unauthSession = client.webSocketSession("/ws/komonbe")
                unauthSession.close()
            }

            // 2. Register driver, booked passenger, and unrelated outsider
            val driverToken = client.post("/api/v1/auth/register") {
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
            }.body<AuthResponseDto>().accessToken

            val passengerToken = client.post("/api/v1/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(
                    RegisterRequestDto(
                        fullName = "Ana Pasajera",
                        email = "ana.ws@gmail.com",
                        password = "Password123!",
                        role = "PASSENGER",
                    ),
                )
            }.body<AuthResponseDto>().accessToken

            val outsiderToken = client.post("/api/v1/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(
                    RegisterRequestDto(
                        fullName = "Mario Externo",
                        email = "mario.ws@gmail.com",
                        password = "Password123!",
                        role = "PASSENGER",
                    ),
                )
            }.body<AuthResponseDto>().accessToken

            // 3. Publish active route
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
                // Verify initial CONNECTED frames & PING/PONG
                val drvConnected = wsJson.decodeFromString<OutgoingWsFrameDto>(
                    (withTimeout(3000) { driverWs.incoming.receive() } as Frame.Text).readText(),
                )
                assertEquals("CONNECTED", drvConnected.type)

                val paxConnected = wsJson.decodeFromString<OutgoingWsFrameDto>(
                    (withTimeout(3000) { passengerWs.incoming.receive() } as Frame.Text).readText(),
                )
                assertEquals("CONNECTED", paxConnected.type)

                outsiderWs.incoming.receive() // consume CONNECTED

                driverWs.send(Frame.Text(wsJson.encodeToString(IncomingWsFrameDto(type = "PING"))))
                val pong = wsJson.decodeFromString<OutgoingWsFrameDto>(
                    (withTimeout(3000) { driverWs.incoming.receive() } as Frame.Text).readText(),
                )
                assertEquals("PONG", pong.type)

                // 4. Reject GPS_LOCATION_UPDATE while route is still ACTIVE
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
                assertEquals("ERROR", statusErr.type)
                assertEquals("INVALID_ROUTE_STATUS", statusErr.code)

                // 5. Passenger reserves seat -> Driver receives NOTIFICATION_EVENT over WebSocket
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

                val bookingNotif = wsJson.decodeFromString<OutgoingWsFrameDto>(
                    (withTimeout(3000) { driverWs.incoming.receive() } as Frame.Text).readText(),
                )
                assertEquals("NOTIFICATION_EVENT", bookingNotif.type)
                assertEquals("NEW_BOOKING_RESERVED", bookingNotif.eventType)
                assertEquals(route.id, bookingNotif.routeId)

                // 6. Driver starts trip -> Passenger receives TRIP_STARTED notification
                val startResp = client.patch("/api/v1/routes/${route.id}/status") {
                    header(HttpHeaders.Authorization, "Bearer $driverToken")
                    contentType(ContentType.Application.Json)
                    setBody(UpdateRouteStatusRequestDto("IN_PROGRESS"))
                }
                assertEquals(HttpStatusCode.OK, startResp.status)

                val startedNotif = wsJson.decodeFromString<OutgoingWsFrameDto>(
                    (withTimeout(3000) { passengerWs.incoming.receive() } as Frame.Text).readText(),
                )
                assertEquals("NOTIFICATION_EVENT", startedNotif.type)
                assertEquals("TRIP_STARTED", startedNotif.eventType)

                // 7. Driver streams live GPS -> Booked Passenger receives GPS_LOCATION_BROADCAST, outsider does not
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
                assertEquals(route.id, gpsBroadcast.routeId)
                assertEquals(16.7155, gpsBroadcast.lat!!, 1e-5)
                assertEquals(42.5, gpsBroadcast.speedKmh!!, 1e-3)
                assertTrue(outsiderWs.incoming.tryReceive().isFailure)

                // 8. Live GPS HTTP snapshot accessible to booked passenger, forbidden to outsider
                val liveSnapResp = client.get("/api/v1/routes/${route.id}/live-location") {
                    header(HttpHeaders.Authorization, "Bearer $passengerToken")
                }
                assertEquals(HttpStatusCode.OK, liveSnapResp.status)
                val snap = liveSnapResp.body<LiveLocationResponseDto>()
                assertEquals(16.7155, snap.lat, 1e-5)

                val outsiderSnapResp = client.get("/api/v1/routes/${route.id}/live-location") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                }
                assertEquals(HttpStatusCode.Forbidden, outsiderSnapResp.status)

                // 9. Completing route emits TRIP_COMPLETED and clears cached live location
                client.patch("/api/v1/routes/${route.id}/status") {
                    header(HttpHeaders.Authorization, "Bearer $driverToken")
                    contentType(ContentType.Application.Json)
                    setBody(UpdateRouteStatusRequestDto("COMPLETED"))
                }
                val completedNotif = wsJson.decodeFromString<OutgoingWsFrameDto>(
                    (withTimeout(3000) { passengerWs.incoming.receive() } as Frame.Text).readText(),
                )
                assertEquals("TRIP_COMPLETED", completedNotif.eventType)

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
