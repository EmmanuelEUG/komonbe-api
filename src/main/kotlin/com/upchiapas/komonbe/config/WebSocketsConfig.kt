package com.upchiapas.komonbe.config

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import kotlin.time.Duration.Companion.seconds

/**
 * POR IMPLEMENTAR (DESHABILITADO EN RUNTIME):
 * Installs Ktor WebSockets for real-time notifications and live driver GPS streaming.
 * Desacoplado temporalmente porque las notificaciones y el monitoreo GPS en vivo
 * operan vía Firebase Cloud Messaging (FCM) y Firebase Realtime Database.
 */
fun Application.configureWebSockets() {
    install(WebSockets) {
        pingPeriod = 15.seconds
        timeout = 30.seconds
        maxFrameSize = Long.MAX_VALUE
        masking = false
    }
}
