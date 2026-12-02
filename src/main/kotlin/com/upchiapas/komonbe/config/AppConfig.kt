package com.upchiapas.komonbe.config

import io.ktor.server.config.ApplicationConfig

/**
 * Strongly typed backend configuration populated from application.conf and environment variables.
 */
data class AppConfig(
    val requestedStorageMode: String,
    val resolvedStorageMode: String,
    val dbUrl: String,
    val dbUser: String,
    val dbPassword: String,
    val jwtSecret: String,
    val jwtIssuer: String,
    val jwtAudience: String,
    val jwtRealm: String,
    val jwtExpiresInMs: Long,
    val googleMapsServerKey: String,
    val peyBaseUrl: String,
    val peyApiKey: String,
    val peyWebhookSecret: String,
    val publicBaseUrl: String,
    val firebaseCredentialsPath: String,
) {
    companion object {
        fun from(config: ApplicationConfig): AppConfig {
            val storageMode = config.propertyOrNull("storage.mode")?.getString()?.trim()?.lowercase() ?: "auto"
            val dbCfg = config.config("database")
            val jwtCfg = config.config("jwt")
            val extCfg = config.config("external")

            val baseConfig = AppConfig(
                requestedStorageMode = storageMode,
                resolvedStorageMode = storageMode,
                dbUrl = dbCfg.property("url").getString(),
                dbUser = dbCfg.property("user").getString(),
                dbPassword = dbCfg.property("password").getString(),
                jwtSecret = jwtCfg.property("secret").getString(),
                jwtIssuer = jwtCfg.property("issuer").getString(),
                jwtAudience = jwtCfg.property("audience").getString(),
                jwtRealm = jwtCfg.property("realm").getString(),
                jwtExpiresInMs = jwtCfg.property("expiresInMs").getString().toLong(),
                googleMapsServerKey = extCfg.propertyOrNull("googleMapsServerKey")?.getString().orEmpty(),
                peyBaseUrl = extCfg.propertyOrNull("peyBaseUrl")?.getString() ?: "https://sandbox.api.pey",
                peyApiKey = extCfg.propertyOrNull("peyApiKey")?.getString().orEmpty(),
                peyWebhookSecret = extCfg.propertyOrNull("peyWebhookSecret")?.getString().orEmpty(),
                publicBaseUrl = extCfg.propertyOrNull("publicBaseUrl")?.getString() ?: "http://localhost:8080",
                firebaseCredentialsPath = extCfg.propertyOrNull("firebaseCredentialsPath")?.getString().orEmpty(),
            )

            val resolved = when (storageMode) {
                "postgres", "memory" -> storageMode
                else -> if (DatabaseFactory.canConnect(baseConfig)) "postgres" else "memory"
            }

            return baseConfig.copy(resolvedStorageMode = resolved)
        }
    }
}
