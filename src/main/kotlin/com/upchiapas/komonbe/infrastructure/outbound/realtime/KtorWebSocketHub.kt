package com.upchiapas.komonbe.infrastructure.outbound.realtime

import com.upchiapas.komonbe.domain.model.LiveDriverLocation
import com.upchiapas.komonbe.domain.model.RealtimeNotification
import com.upchiapas.komonbe.domain.port.RealtimeEventPort
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.OutgoingWsFrameDto
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * POR IMPLEMENTAR (DESHABILITADO EN RUNTIME):
 * Thread-safe WebSocket connection registry and dispatcher delivering real-time
 * notifications and live driver GPS telemetry per authenticated userId.
 * Se conserva desacoplado de DI/Application.kt mientras Push + GPS usan Firebase.
 */
class KtorWebSocketHub : RealtimeEventPort {
    private val logger = LoggerFactory.getLogger(KtorWebSocketHub::class.java)
    private val sessionsByUser = ConcurrentHashMap<Int, CopyOnWriteArrayList<WebSocketSession>>()
    private val latestLocationByRoute = ConcurrentHashMap<Int, LiveDriverLocation>()

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun registerSession(userId: Int, session: WebSocketSession) {
        val list = sessionsByUser.computeIfAbsent(userId) { CopyOnWriteArrayList() }
        list.add(session)
        logger.debug("WebSocket conectado userId={} sesionesActivas={}", userId, list.size)
    }

    fun unregisterSession(userId: Int, session: WebSocketSession) {
        val list = sessionsByUser[userId] ?: return
        list.remove(session)
        if (list.isEmpty()) {
            sessionsByUser.remove(userId, list)
        }
        logger.debug("WebSocket desconectado userId={}", userId)
    }

    override suspend fun sendNotificationToUser(userId: Int, notification: RealtimeNotification): Boolean {
        val frame = OutgoingWsFrameDto(
            type = "NOTIFICATION_EVENT",
            userId = userId,
            eventType = notification.eventType,
            title = notification.title,
            body = notification.body,
            routeId = notification.routeId,
            bookingId = notification.bookingId,
            data = notification.data,
            timestamp = notification.timestamp.toString(),
        )
        return sendFrameToUser(userId, json.encodeToString(frame))
    }

    override suspend fun broadcastDriverLocation(
        passengerIds: List<Int>,
        location: LiveDriverLocation,
    ): Int {
        latestLocationByRoute[location.routeId] = location
        if (passengerIds.isEmpty()) return 0

        val frameJson = json.encodeToString(
            OutgoingWsFrameDto(
                type = "GPS_LOCATION_BROADCAST",
                routeId = location.routeId,
                driverId = location.driverId,
                lat = location.point.lat,
                lng = location.point.lng,
                speedKmh = location.speedKmh,
                heading = location.heading,
                timestamp = location.timestamp.toString(),
            ),
        )

        var deliveredCount = 0
        for (passengerId in passengerIds.distinct()) {
            if (sendFrameToUser(passengerId, frameJson)) {
                deliveredCount++
            }
        }
        return deliveredCount
    }

    override fun getLatestDriverLocation(routeId: Int): LiveDriverLocation? = latestLocationByRoute[routeId]

    override fun clearRouteLocation(routeId: Int) {
        latestLocationByRoute.remove(routeId)
    }

    private suspend fun sendFrameToUser(userId: Int, payload: String): Boolean {
        val userSessions = sessionsByUser[userId] ?: return false
        var sentToAny = false
        for (session in userSessions) {
            try {
                session.send(Frame.Text(payload))
                sentToAny = true
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                unregisterSession(userId, session)
            }
        }
        return sentToAny
    }
}
