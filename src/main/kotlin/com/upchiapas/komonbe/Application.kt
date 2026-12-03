package com.upchiapas.komonbe

import com.upchiapas.komonbe.config.AppConfig
import com.upchiapas.komonbe.config.configureCors
import com.upchiapas.komonbe.config.configureDI
import com.upchiapas.komonbe.config.configureLogging
import com.upchiapas.komonbe.config.configureRouting
import com.upchiapas.komonbe.config.configureSecurity
import com.upchiapas.komonbe.config.configureSerialization
import com.upchiapas.komonbe.config.configureStatusPages
import io.ktor.server.application.Application
import io.ktor.server.application.log
import io.ktor.server.netty.EngineMain

/**
 * Main entry point launching Ktor Netty engine from HOCON configuration.
 */
fun main(args: Array<String>) {
    EngineMain.main(args)
}

/**
 * Core Ktor application module wiring HTTP plugins, Hexagonal DI, security, and API v1 routes.
 */
fun Application.module() {
    val appConfig = AppConfig.from(environment.config)

    if (appConfig.requestedStorageMode == "auto" && appConfig.resolvedStorageMode == "memory") {
        log.warn(
            "PostgreSQL no detectado en '${appConfig.dbUrl}'; iniciando KomonBe API en modo memoria espacial (ideal para pruebas locales sin Docker).",
        )
    } else {
        log.info("KomonBe API iniciada con almacenamiento: ${appConfig.resolvedStorageMode}")
    }

    configureSerialization()
    configureCors()
    configureLogging()
    configureStatusPages()
    // WebSockets deshabilitados en arranque ("por implementar": reemplazados por Firebase FCM + Realtime DB)
    configureSecurity(appConfig)
    configureDI(appConfig)
    configureRouting(appConfig)
}
