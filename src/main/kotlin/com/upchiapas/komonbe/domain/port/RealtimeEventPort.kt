package com.upchiapas.komonbe.domain.port

import com.upchiapas.komonbe.domain.model.LiveDriverLocation
import com.upchiapas.komonbe.domain.model.RealtimeNotification

/**
 * Outbound port delivering in-app notifications and live GPS telemetry over active WebSocket sessions.
 */
interface RealtimeEventPort {
    suspend fun sendNotificationToUser(userId: Int, notification: RealtimeNotification): Boolean
    suspend fun broadcastDriverLocation(passengerIds: List<Int>, location: LiveDriverLocation): Int
    fun getLatestDriverLocation(routeId: Int): LiveDriverLocation?
    fun clearRouteLocation(routeId: Int)
}

object NoOpRealtimeEventPort : RealtimeEventPort {
    override suspend fun sendNotificationToUser(userId: Int, notification: RealtimeNotification): Boolean = false
    override suspend fun broadcastDriverLocation(passengerIds: List<Int>, location: LiveDriverLocation): Int = 0
    override fun getLatestDriverLocation(routeId: Int): LiveDriverLocation? = null
    override fun clearRouteLocation(routeId: Int) = Unit
}
