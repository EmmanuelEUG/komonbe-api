package com.upchiapas.komonbe.domain.port

/**
 * Outbound messaging port for sending Firebase Cloud Messaging push notifications.
 */
interface PushNotificationPort {
    suspend fun sendToDevice(
        fcmToken: String,
        title: String,
        body: String,
        data: Map<String, String> = emptyMap(),
    ): Boolean
}
