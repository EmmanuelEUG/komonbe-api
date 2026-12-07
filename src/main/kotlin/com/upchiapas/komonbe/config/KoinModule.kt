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
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.CodiPaymentPort
import com.upchiapas.komonbe.domain.port.ContactRepositoryPort
import com.upchiapas.komonbe.domain.port.DeviceRepositoryPort
import com.upchiapas.komonbe.domain.port.NoOpRealtimeEventPort
import com.upchiapas.komonbe.domain.port.PasswordHasherPort
import com.upchiapas.komonbe.domain.port.PushNotificationPort
import com.upchiapas.komonbe.domain.port.RealtimeEventPort
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort
import com.upchiapas.komonbe.domain.port.RoutingProviderPort
import com.upchiapas.komonbe.domain.port.TokenProviderPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import com.upchiapas.komonbe.infrastructure.outbound.maps.GoogleRoutesAdapter
import com.upchiapas.komonbe.infrastructure.outbound.payments.PeyCodiAdapter
import com.upchiapas.komonbe.infrastructure.outbound.persistence.ExposedBookingRepository
import com.upchiapas.komonbe.infrastructure.outbound.persistence.ExposedContactRepository
import com.upchiapas.komonbe.infrastructure.outbound.persistence.ExposedDeviceRepository
import com.upchiapas.komonbe.infrastructure.outbound.persistence.ExposedRouteRepository
import com.upchiapas.komonbe.infrastructure.outbound.persistence.ExposedUserRepository
import com.upchiapas.komonbe.infrastructure.outbound.persistence.InMemoryBookingRepository
import com.upchiapas.komonbe.infrastructure.outbound.persistence.InMemoryContactRepository
import com.upchiapas.komonbe.infrastructure.outbound.persistence.InMemoryDeviceRepository
import com.upchiapas.komonbe.infrastructure.outbound.persistence.InMemoryPersistenceStore
import com.upchiapas.komonbe.infrastructure.outbound.persistence.InMemoryRouteRepository
import com.upchiapas.komonbe.infrastructure.outbound.persistence.InMemoryUserRepository
import com.upchiapas.komonbe.infrastructure.outbound.push.FirebaseAdminPushAdapter
import com.upchiapas.komonbe.infrastructure.outbound.security.BCryptPasswordHasher
import com.upchiapas.komonbe.infrastructure.outbound.security.JwtTokenProvider
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import kotlinx.serialization.json.Json
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.ktor.plugin.Koin
import org.koin.logger.slf4jLogger

/**
 * Installs Koin DI and binds Hexagonal domain ports to their runtime infrastructure adapters.
 */
fun Application.configureDI(appConfig: AppConfig) {
    val httpClient = HttpClient(Java) {
        install(ContentNegotiation) {
            json(
                Json {
                    ignoreUnknownKeys = true
                    encodeDefaults = true
                },
            )
        }
    }

    if (appConfig.resolvedStorageMode == "postgres") {
        DatabaseFactory.init(appConfig)
    }

    monitor.subscribe(ApplicationStopped) {
        httpClient.close()
        DatabaseFactory.close()
    }

    install(Koin) {
        slf4jLogger()
        modules(buildKomonBeModule(appConfig, httpClient))
    }
}

fun buildKomonBeModule(appConfig: AppConfig, httpClient: HttpClient): Module = module {
    single { appConfig }
    single { httpClient }

    if (appConfig.resolvedStorageMode == "postgres") {
        single<UserRepositoryPort> { ExposedUserRepository() }
        single<RouteRepositoryPort> { ExposedRouteRepository() }
        single<BookingRepositoryPort> { ExposedBookingRepository() }
        single<ContactRepositoryPort> { ExposedContactRepository() }
        single<DeviceRepositoryPort> { ExposedDeviceRepository() }
    } else {
        single { InMemoryPersistenceStore() }
        single<UserRepositoryPort> { InMemoryUserRepository(get()) }
        single<RouteRepositoryPort> { InMemoryRouteRepository(get()) }
        single<BookingRepositoryPort> { InMemoryBookingRepository(get()) }
        single<ContactRepositoryPort> { InMemoryContactRepository(get()) }
        single<DeviceRepositoryPort> { InMemoryDeviceRepository(get()) }
    }

    // Security adapters
    single<PasswordHasherPort> { BCryptPasswordHasher() }
    single<TokenProviderPort> {
        JwtTokenProvider(
            secret = appConfig.jwtSecret,
            issuer = appConfig.jwtIssuer,
            audience = appConfig.jwtAudience,
            expiresInMs = appConfig.jwtExpiresInMs,
        )
    }

    // External API adapters
    single<RoutingProviderPort> {
        GoogleRoutesAdapter(
            httpClient = get(),
            apiKey = appConfig.googleMapsServerKey,
        )
    }
    single<CodiPaymentPort> {
        PeyCodiAdapter(
            httpClient = get(),
            baseUrl = appConfig.peyBaseUrl,
            apiKey = appConfig.peyApiKey,
            webhookSecret = appConfig.peyWebhookSecret,
            publicBaseUrl = appConfig.publicBaseUrl,
            sandboxSigningSecret = appConfig.peyWebhookSecret.ifBlank { appConfig.jwtSecret },
        )
    }
    single<PushNotificationPort> {
        FirebaseAdminPushAdapter(
            credentialsPath = appConfig.firebaseCredentialsPath,
        )
    }
    // WebSocket hub desacoplado ("por implementar"): Notificaciones y GPS migrados a Firebase FCM + Realtime DB
    single<RealtimeEventPort> { NoOpRealtimeEventPort }

    // Auth & profile use cases
    factory { RegisterUserUseCase(get(), get(), get()) }
    factory { LoginUserUseCase(get(), get(), get()) }
    factory { GetUserProfileUseCase(get()) }
    factory { UpdateVehicleUseCase(get()) }
    factory { UpdateFcmTokenUseCase(get()) }

    // Routes use cases
    factory { PreviewRouteUseCase(get(), get()) }
    factory { PublishRouteUseCase(get(), get(), get()) }
    factory { GetDriverRoutesUseCase(get(), get()) }
    factory { UpdateRouteStatusUseCase(get(), get(), get(), get(), get()) }
    factory { RequestRouteRefundsUseCase(get(), get(), get(), get(), get(), get()) }
    factory { SearchRoutesUseCase(get(), get()) }
    factory { GetRouteDetailsUseCase(get()) }

    // Booking & CoDi payment use cases
    factory { ReserveSeatUseCase(get(), get(), get(), get()) }
    factory { CancelReservationUseCase(get(), get(), get(), get()) }
    factory { GetPassengerBookingsUseCase(get(), get()) }
    factory { CreateDriverCodiOrderUseCase(get(), get()) }
    factory { CreateRefundQrUseCase(get(), get()) }
    factory { CheckPaymentStatusUseCase(get()) }
    factory { ProcessCodiWebhookUseCase(get(), get(), get(), get(), get()) }
    factory { PayBookingByCodiQrUseCase(get(), get(), get(), get()) }
    factory { PayRefundByCodiQrUseCase(get(), get(), get(), get()) }

    // Support / Contact & Devices use cases
    factory { SubmitContactMessageUseCase(get()) }
    factory { GetMyContactMessagesUseCase(get()) }
    factory { RegisterDeviceUseCase(get(), get()) }
    factory { UnregisterDeviceUseCase(get(), get()) }
}
