package com.upchiapas.komonbe.infrastructure.outbound.push

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.Message
import com.google.firebase.messaging.Notification
import com.upchiapas.komonbe.domain.port.PushNotificationPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Sends Firebase Cloud Messaging HTTP v1 notifications via Firebase Admin SDK when credentials exist,
 * logging dispatched payloads transparently in local dev mode when credentials are omitted.
 */
class FirebaseAdminPushAdapter(
    credentialsPath: String,
) : PushNotificationPort {
    private val logger = LoggerFactory.getLogger(FirebaseAdminPushAdapter::class.java)
    private val firebaseEnabled: Boolean = initializeFirebaseIfAvailable(credentialsPath)

    private fun initializeFirebaseIfAvailable(credentialsPath: String): Boolean {
        val file = File(credentialsPath)
        if (credentialsPath.isBlank() || !file.exists() || !file.isFile || file.length() == 0L) {
            logger.warn("Cuenta de servicio Firebase no encontrada en '{}'; notificaciones Push operarán en modo log local", credentialsPath)
            return false
        }

        return runCatching {
            if (FirebaseApp.getApps().isEmpty()) {
                file.inputStream().use { stream ->
                    val options = FirebaseOptions.builder()
                        .setCredentials(GoogleCredentials.fromStream(stream))
                        .build()
                    FirebaseApp.initializeApp(options)
                }
            }
            logger.info("Firebase Admin SDK inicializado correctamente desde '{}'", credentialsPath)
            true
        }.getOrElse { error ->
            logger.error("No se pudo inicializar Firebase Admin SDK: {}", error.message)
            false
        }
    }

    override suspend fun sendToDevice(
        fcmToken: String,
        title: String,
        body: String,
        data: Map<String, String>,
    ): Boolean {
        if (fcmToken.isBlank()) return false

        if (!firebaseEnabled) {
            logger.info(
                "[FCM Local Dispatch] token={}... title='{}' body='{}' data={}",
                fcmToken.take(16),
                title,
                body,
                data,
            )
            return true
        }

        return withContext(Dispatchers.IO) {
            runCatching {
                val message = Message.builder()
                    .setToken(fcmToken)
                    .setNotification(
                        Notification.builder()
                            .setTitle(title)
                            .setBody(body)
                            .build(),
                    )
                    .putAllData(data)
                    .setAndroidConfig(
                        AndroidConfig.builder()
                            .setPriority(AndroidConfig.Priority.HIGH)
                            .setNotification(
                                AndroidNotification.builder()
                                    .setChannelId("komonbe_trips_channel")
                                    .build(),
                            )
                            .build(),
                    )
                    .build()

                val messageId = FirebaseMessaging.getInstance().send(message)
                logger.info("Notificación FCM enviada id={}", messageId)
                true
            }.getOrElse { error ->
                logger.error("Error enviando notificación FCM a token={}...: {}", fcmToken.take(12), error.message)
                false
            }
        }
    }
}
