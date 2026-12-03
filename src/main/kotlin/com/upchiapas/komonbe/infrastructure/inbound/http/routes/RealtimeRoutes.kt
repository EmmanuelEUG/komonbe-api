package com.upchiapas.komonbe.infrastructure.inbound.http.routes

import com.upchiapas.komonbe.application.realtime.BroadcastDriverLocationUseCase
import com.upchiapas.komonbe.application.realtime.GetLiveRouteLocationUseCase
import com.upchiapas.komonbe.domain.exception.KomonBeException
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.IncomingWsFrameDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.LiveLocationResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.OutgoingWsFrameDto
import com.upchiapas.komonbe.infrastructure.outbound.realtime.KtorWebSocketHub
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

private val wsJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * POR IMPLEMENTAR (DESHABILITADO EN RUNTIME):
 * Registers the JWT-authenticated WebSocket endpoint (/ws/komonbe) for real-time notifications
 * and driver GPS streaming, plus the REST snapshot endpoint for initial map hydration.
 * Permanece desacoplado de `RoutingConfig.kt` mientras Firebase FCM y Realtime Database cubren el tiempo real.
 */
fun Route.realtimeRoutes(
    webSocketHub: KtorWebSocketHub,
    broadcastLocation: BroadcastDriverLocationUseCase,
    getLiveLocation: GetLiveRouteLocationUseCase,
) {
    webSocket("/ws/komonbe") {
        val userId = call.principal<JWTPrincipal>()
            ?.payload
            ?.getClaim("userId")
            ?.asInt()

        if (userId == null) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "JWT sin userId válido"))
            return@webSocket
        }

        webSocketHub.registerSession(userId, this)
        try {
            send(
                Frame.Text(
                    wsJson.encodeToString(
                        OutgoingWsFrameDto(
                            type = "CONNECTED",
                            userId = userId,
                            message = "Canal KomonBe en tiempo real conectado",
                            timestamp = Instant.now().toString(),
                        ),
                    ),
                ),
            )

            for (frame in incoming) {
                if (frame !is Frame.Text) continue
                val rawText = frame.readText()
                val parsed = runCatching { wsJson.decodeFromString<IncomingWsFrameDto>(rawText) }.getOrNull()
                if (parsed == null) {
                    send(Frame.Text(buildErrorFrame("INVALID_FRAME", "Trama JSON WebSocket inválida")))
                    continue
                }

                when (parsed.type.uppercase()) {
                    "PING" -> {
                        send(
                            Frame.Text(
                                wsJson.encodeToString(
                                    OutgoingWsFrameDto(
                                        type = "PONG",
                                        userId = userId,
                                        timestamp = Instant.now().toString(),
                                    ),
                                ),
                            ),
                        )
                    }

                    "GPS_LOCATION_UPDATE" -> {
                        val routeId = parsed.routeId
                        val lat = parsed.lat
                        val lng = parsed.lng
                        if (routeId == null || lat == null || lng == null) {
                            send(
                                Frame.Text(
                                    buildErrorFrame(
                                        code = "INVALID_GPS_PAYLOAD",
                                        message = "routeId, lat y lng son obligatorios para GPS_LOCATION_UPDATE",
                                    ),
                                ),
                            )
                            continue
                        }

                        try {
                            broadcastLocation(
                                driverId = userId,
                                routeId = routeId,
                                lat = lat,
                                lng = lng,
                                speedKmh = parsed.speedKmh ?: 0.0,
                                heading = parsed.heading ?: 0.0,
                            )
                        } catch (ex: KomonBeException) {
                            send(Frame.Text(buildErrorFrame(ex.code, ex.message)))
                        }
                    }

                    else -> {
                        send(
                            Frame.Text(
                                buildErrorFrame("UNSUPPORTED_EVENT", "Tipo de trama no soportado: ${parsed.type}"),
                            ),
                        )
                    }
                }
            }
        } finally {
            webSocketHub.unregisterSession(userId, this)
        }
    }

    get("/api/v1/routes/{routeId}/live-location") {
        val routeId = call.requireIntPathParam("routeId")
        val location = getLiveLocation(routeId = routeId, requesterId = call.userId())
        call.respond(
            HttpStatusCode.OK,
            LiveLocationResponseDto(
                routeId = location.routeId,
                driverId = location.driverId,
                lat = location.point.lat,
                lng = location.point.lng,
                speedKmh = location.speedKmh,
                heading = location.heading,
                timestamp = location.timestamp.toString(),
            ),
        )
    }
}

private fun buildErrorFrame(code: String, message: String): String = wsJson.encodeToString(
    OutgoingWsFrameDto(
        type = "ERROR",
        code = code,
        message = message,
        timestamp = Instant.now().toString(),
    ),
)
