package com.upchiapas.komonbe.domain.model

import java.time.Instant

/**
 * In-app real-time notification payload pushed over authenticated WebSocket sessions.
 */
data class RealtimeNotification(
    val eventType: String,
    val title: String,
    val body: String,
    val routeId: Int? = null,
    val bookingId: Int? = null,
    val data: Map<String, String> = emptyMap(),
    val timestamp: Instant = Instant.now(),
)

/**
 * Live driver GPS telemetry point transmitted while an active route is IN_PROGRESS.
 */
data class LiveDriverLocation(
    val routeId: Int,
    val driverId: Int,
    val point: GeoPoint,
    val speedKmh: Double = 0.0,
    val heading: Double = 0.0,
    val timestamp: Instant = Instant.now(),
)
