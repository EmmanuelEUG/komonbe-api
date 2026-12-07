package com.upchiapas.komonbe.application.routes

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.ConflictException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.RealtimeNotification
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.model.TripRoute
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.NoOpRealtimeEventPort
import com.upchiapas.komonbe.domain.port.PushNotificationPort
import com.upchiapas.komonbe.domain.port.RealtimeEventPort
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Updates route lifecycle status and dispatches real-time WebSocket + Push FCM notifications
 * to booked passengers when the driver starts, completes, or cancels the trip.
 */
class UpdateRouteStatusUseCase(
    private val routeRepo: RouteRepositoryPort,
    private val bookingRepo: BookingRepositoryPort,
    private val userRepo: UserRepositoryPort,
    private val pushPort: PushNotificationPort,
    private val realtimePort: RealtimeEventPort = NoOpRealtimeEventPort,
) {
    suspend operator fun invoke(routeId: Int, driverId: Int, targetStatus: RouteStatus): TripRoute {
        val existing = routeRepo.findById(routeId)
            ?: throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")

        if (existing.driverId != driverId) {
            throw AuthorizationException("Solo el conductor propietario puede actualizar esta ruta")
        }

        validateTransition(existing.status, targetStatus)
        validateBookingsForTransition(routeId, targetStatus)
        val updated = routeRepo.updateStatus(routeId, targetStatus)

        if (targetStatus == RouteStatus.COMPLETED || targetStatus == RouteStatus.CANCELLED) {
            realtimePort.clearRouteLocation(routeId)
        }

        if (targetStatus == RouteStatus.IN_PROGRESS ||
            targetStatus == RouteStatus.CANCELLED ||
            targetStatus == RouteStatus.COMPLETED
        ) {
            notifyPassengers(updated, targetStatus)
        }

        return updated
    }

    private fun validateTransition(current: RouteStatus, target: RouteStatus) {
        val allowed = when (current) {
            RouteStatus.ACTIVE, RouteStatus.FULL ->
                target == RouteStatus.IN_PROGRESS || target == RouteStatus.CANCELLED
            RouteStatus.IN_PROGRESS ->
                target == RouteStatus.COMPLETED
            RouteStatus.COMPLETED, RouteStatus.CANCELLED -> false
        }
        if (!allowed) {
            throw ValidationException(
                message = "No es posible cambiar la ruta de estado $current a $target",
                code = "INVALID_STATUS_TRANSITION",
            )
        }
    }

    private suspend fun validateBookingsForTransition(routeId: Int, targetStatus: RouteStatus) {
        if (targetStatus != RouteStatus.CANCELLED && targetStatus != RouteStatus.IN_PROGRESS) return
        val bookings = bookingRepo.findActiveBookingsByRouteId(routeId)

        if (targetStatus == RouteStatus.CANCELLED) {
            val hasUnrefundedPaid = bookings.any {
                it.status == BookingStatus.PAID || it.status == BookingStatus.REFUND_PENDING
            }
            if (hasUnrefundedPaid) {
                throw ConflictException(
                    message = "Hay pasajeros con pago CoDi acreditado. Genera y paga su QR de reembolso antes de cancelar la ruta.",
                    code = "PAID_BOOKINGS_REQUIRE_REFUND",
                )
            }
        }

        if (targetStatus == RouteStatus.IN_PROGRESS) {
            val hasUnpaidActiveBooking = bookings.any {
                it.status == BookingStatus.RESERVED ||
                    it.status == BookingStatus.PENDING_PAYMENT ||
                    it.status == BookingStatus.REFUND_PENDING
            }
            if (hasUnpaidActiveBooking) {
                throw ConflictException(
                    message = "Todos los pasajeros con reserva activa deben completar su pago CoDi antes de iniciar el viaje.",
                    code = "UNPAID_BOOKINGS_REQUIRE_PAYMENT",
                )
            }
        }
    }

    private suspend fun notifyPassengers(route: TripRoute, status: RouteStatus) = coroutineScope {
        val bookings = bookingRepo.findActiveBookingsByRouteId(route.id).filter { booking ->
            booking.status != BookingStatus.REFUNDED && booking.status != BookingStatus.FAILED
        }
        val (title, body, eventType) = when (status) {
            RouteStatus.IN_PROGRESS -> Triple(
                "¡Tu viaje ha iniciado!",
                "${route.driverName} salió hacia ${route.destinationName}. Prepárate en tu punto de abordaje.",
                "TRIP_STARTED",
            )
            RouteStatus.COMPLETED -> Triple(
                "Viaje finalizado",
                "Llegaste a destino en la ruta ${route.originName} -> ${route.destinationName}.",
                "TRIP_COMPLETED",
            )
            else -> Triple(
                "Viaje cancelado por el conductor",
                "La ruta ${route.originName} -> ${route.destinationName} fue cancelada (no se realizaron cargos).",
                "TRIP_CANCELLED",
            )
        }

        bookings.map { booking ->
            async {
                val payload = mapOf(
                    "eventType" to eventType,
                    "routeId" to route.id.toString(),
                    "bookingId" to booking.id.toString(),
                )
                realtimePort.sendNotificationToUser(
                    userId = booking.passengerId,
                    notification = RealtimeNotification(
                        eventType = eventType,
                        title = title,
                        body = body,
                        routeId = route.id,
                        bookingId = booking.id,
                        data = payload,
                    ),
                )

                val token = userRepo.findById(booking.passengerId)?.fcmToken
                if (!token.isNullOrBlank()) {
                    pushPort.sendToDevice(
                        fcmToken = token,
                        title = title,
                        body = body,
                        data = payload,
                    )
                }
            }
        }.awaitAll()
    }
}
