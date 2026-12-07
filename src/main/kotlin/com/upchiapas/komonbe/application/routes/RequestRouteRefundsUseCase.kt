package com.upchiapas.komonbe.application.routes

import com.upchiapas.komonbe.application.booking.CreateRefundQrUseCase
import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.DriverRouteWithBookings
import com.upchiapas.komonbe.domain.model.RealtimeNotification
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.NoOpRealtimeEventPort
import com.upchiapas.komonbe.domain.port.PushNotificationPort
import com.upchiapas.komonbe.domain.port.RealtimeEventPort
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Locale

/**
 * Initiates bilateral CoDi refund QR generation for all paid passengers on a route
 * when the driver requests route cancellation, alerting passengers via FCM push.
 */
class RequestRouteRefundsUseCase(
    private val routeRepo: RouteRepositoryPort,
    private val bookingRepo: BookingRepositoryPort,
    private val userRepo: UserRepositoryPort,
    private val createRefundQr: CreateRefundQrUseCase,
    private val pushPort: PushNotificationPort,
    private val realtimePort: RealtimeEventPort = NoOpRealtimeEventPort,
) {
    suspend operator fun invoke(routeId: Int, driverId: Int): DriverRouteWithBookings = coroutineScope {
        val route = routeRepo.findById(routeId)
            ?: throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")
        if (route.driverId != driverId) {
            throw AuthorizationException("Solo el conductor propietario puede solicitar reembolsos en esta ruta")
        }
        if (route.status != RouteStatus.ACTIVE && route.status != RouteStatus.FULL) {
            throw ValidationException(
                message = "Solo se pueden solicitar reembolsos de cancelación en rutas activas antes de iniciar",
                code = "INVALID_STATUS_TRANSITION",
            )
        }

        val paidBookings = bookingRepo.findActiveBookingsByRouteId(routeId)
            .filter { it.status == BookingStatus.PAID || it.status == BookingStatus.REFUND_PENDING }

        paidBookings.map { booking ->
            async {
                val (updated, _) = createRefundQr(booking.id, driverId)
                val amountStr = String.format(Locale.US, "%.2f", updated.amount)
                val payload = mapOf(
                    "eventType" to "REFUND_REQUESTED",
                    "routeId" to routeId.toString(),
                    "bookingId" to updated.id.toString(),
                    "amount" to amountStr,
                )
                val title = "Conductor solicita cancelar viaje"
                val body = "Abre Mis Viajes y muestra tu QR CoDi para recibir tu reembolso de \$$amountStr MXN."

                realtimePort.sendNotificationToUser(
                    userId = updated.passengerId,
                    notification = RealtimeNotification(
                        eventType = "REFUND_REQUESTED",
                        title = title,
                        body = body,
                        routeId = routeId,
                        bookingId = updated.id,
                        data = payload,
                    ),
                )
                val token = userRepo.findById(updated.passengerId)?.fcmToken
                if (!token.isNullOrBlank()) {
                    pushPort.sendToDevice(token, title, body, payload)
                }
            }
        }.awaitAll()

        routeRepo.findDriverRoutesWithBookings(driverId).firstOrNull { it.route.id == routeId }
            ?: DriverRouteWithBookings(route = route, bookings = bookingRepo.findActiveBookingsByRouteId(routeId))
    }
}
