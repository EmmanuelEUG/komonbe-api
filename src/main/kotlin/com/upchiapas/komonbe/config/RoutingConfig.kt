package com.upchiapas.komonbe.config

import com.upchiapas.komonbe.application.auth.GetUserProfileUseCase
import com.upchiapas.komonbe.application.auth.LoginUserUseCase
import com.upchiapas.komonbe.application.auth.RegisterUserUseCase
import com.upchiapas.komonbe.application.auth.UpdateFcmTokenUseCase
import com.upchiapas.komonbe.application.auth.UpdateVehicleUseCase
import com.upchiapas.komonbe.application.booking.CancelReservationUseCase
import com.upchiapas.komonbe.application.booking.CheckPaymentStatusUseCase
import com.upchiapas.komonbe.application.booking.CreateDriverCodiOrderUseCase
import com.upchiapas.komonbe.application.booking.CreateRefundQrUseCase
import com.upchiapas.komonbe.application.booking.GetPassengerBookingsUseCase
import com.upchiapas.komonbe.application.booking.PayBookingByCodiQrUseCase
import com.upchiapas.komonbe.application.booking.PayRefundByCodiQrUseCase
import com.upchiapas.komonbe.application.booking.ProcessCodiWebhookUseCase
import com.upchiapas.komonbe.application.booking.ReserveSeatUseCase
import com.upchiapas.komonbe.application.contact.GetMyContactMessagesUseCase
import com.upchiapas.komonbe.application.contact.SubmitContactMessageUseCase
import com.upchiapas.komonbe.application.device.RegisterDeviceUseCase
import com.upchiapas.komonbe.application.device.UnregisterDeviceUseCase
import com.upchiapas.komonbe.application.routes.GetDriverRoutesUseCase
import com.upchiapas.komonbe.application.routes.GetRouteDetailsUseCase
import com.upchiapas.komonbe.application.routes.PreviewRouteUseCase
import com.upchiapas.komonbe.application.routes.PublishRouteUseCase
import com.upchiapas.komonbe.application.routes.RequestRouteRefundsUseCase
import com.upchiapas.komonbe.application.routes.SearchRoutesUseCase
import com.upchiapas.komonbe.application.routes.UpdateRouteStatusUseCase
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.HealthResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.routes.authPublicRoutes
import com.upchiapas.komonbe.infrastructure.inbound.http.routes.bookingProtectedRoutes
import com.upchiapas.komonbe.infrastructure.inbound.http.routes.contactProtectedRoutes
import com.upchiapas.komonbe.infrastructure.inbound.http.routes.contactPublicRoutes
import com.upchiapas.komonbe.infrastructure.inbound.http.routes.deviceProtectedRoutes
import com.upchiapas.komonbe.infrastructure.inbound.http.routes.paymentWebhookRoutes
import com.upchiapas.komonbe.infrastructure.inbound.http.routes.tripRoutes
import com.upchiapas.komonbe.infrastructure.inbound.http.routes.userProtectedRoutes
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.swagger.swaggerUI
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import org.koin.ktor.ext.inject
import java.io.File

/**
 * Registers public routes, Swagger UI documentation, health check, and JWT-authenticated endpoints.
 */
fun Application.configureRouting(appConfig: AppConfig) {
    val registerUser by inject<RegisterUserUseCase>()
    val loginUser by inject<LoginUserUseCase>()
    val getUserProfile by inject<GetUserProfileUseCase>()
    val updateVehicle by inject<UpdateVehicleUseCase>()
    val updateFcmToken by inject<UpdateFcmTokenUseCase>()

    val previewRoute by inject<PreviewRouteUseCase>()
    val publishRoute by inject<PublishRouteUseCase>()
    val getDriverRoutes by inject<GetDriverRoutesUseCase>()
    val updateRouteStatus by inject<UpdateRouteStatusUseCase>()
    val requestRouteRefunds by inject<RequestRouteRefundsUseCase>()
    val searchRoutes by inject<SearchRoutesUseCase>()
    val getRouteDetails by inject<GetRouteDetailsUseCase>()

    val reserveSeat by inject<ReserveSeatUseCase>()
    val cancelReservation by inject<CancelReservationUseCase>()
    val getPassengerBookings by inject<GetPassengerBookingsUseCase>()
    val createDriverCodiOrder by inject<CreateDriverCodiOrderUseCase>()
    val createRefundQr by inject<CreateRefundQrUseCase>()
    val checkPaymentStatus by inject<CheckPaymentStatusUseCase>()
    val processCodiWebhook by inject<ProcessCodiWebhookUseCase>()
    val payBookingByCodiQr by inject<PayBookingByCodiQrUseCase>()
    val payRefundByCodiQr by inject<PayRefundByCodiQrUseCase>()

    val submitContactMessage by inject<SubmitContactMessageUseCase>()
    val getMyContactMessages by inject<GetMyContactMessagesUseCase>()
    val registerDevice by inject<RegisterDeviceUseCase>()
    val unregisterDevice by inject<UnregisterDeviceUseCase>()

    routing {
        get("/health") {
            val firebaseConfigured = appConfig.firebaseCredentialsPath.isNotBlank() &&
                File(appConfig.firebaseCredentialsPath).let { it.exists() && it.length() > 0 }
            call.respond(
                HttpStatusCode.OK,
                HealthResponseDto(
                    status = "UP",
                    service = "komonbe-api",
                    version = "1.0.0",
                    storageMode = appConfig.resolvedStorageMode,
                    googleMapsConfigured = appConfig.googleMapsServerKey.isNotBlank(),
                    apiPeyConfigured = appConfig.peyApiKey.isNotBlank(),
                    firebaseConfigured = firebaseConfigured,
                    webSocketEnabled = false,
                ),
            )
        }

        swaggerUI(path = "swagger", swaggerFile = "openapi/documentation.yaml")

        // Public authentication, contact support & api.pey / CoDi Sandbox routes
        authPublicRoutes(registerUser, loginUser)
        contactPublicRoutes(submitContactMessage)
        paymentWebhookRoutes(processCodiWebhook, payBookingByCodiQr, payRefundByCodiQr)

        // Authenticated /api/v1 endpoints protected by Bearer JWT
        authenticate("auth-jwt") {
            userProtectedRoutes(getUserProfile, updateVehicle, updateFcmToken)
            deviceProtectedRoutes(registerDevice, unregisterDevice)
            contactProtectedRoutes(submitContactMessage, getMyContactMessages)
            tripRoutes(
                previewRoute = previewRoute,
                publishRoute = publishRoute,
                getDriverRoutes = getDriverRoutes,
                updateRouteStatus = updateRouteStatus,
                requestRouteRefunds = requestRouteRefunds,
                searchRoutes = searchRoutes,
                getRouteDetails = getRouteDetails,
            )
            bookingProtectedRoutes(
                reserveSeat = reserveSeat,
                cancelReservation = cancelReservation,
                getPassengerBookings = getPassengerBookings,
                createDriverCodiOrder = createDriverCodiOrder,
                createRefundQr = createRefundQr,
                checkPaymentStatus = checkPaymentStatus,
                payBookingByCodiQr = payBookingByCodiQr,
                payRefundByCodiQr = payRefundByCodiQr,
            )
            // realtimeRoutes(...) deshabilitado ("por implementar"): reemplazado por Firebase FCM + Realtime DB
        }
    }
}
