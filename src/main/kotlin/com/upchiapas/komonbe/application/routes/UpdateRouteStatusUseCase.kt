package com.upchiapas.komonbe.application.routes

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.domain.model.TripRoute
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.PushNotificationPort
import com.upchiapas.komonbe.domain.port.RouteRepositoryPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Updates route lifecycle status and dispatches Push FCM notifications to booked passengers
 * when the driver starts or cancels the trip.
 */
class UpdateRouteStatusUseCase(
    private val routeRepo: RouteRepositoryPort,
    private val bookingRepo: BookingRepositoryPort,
    private val userRepo: UserRepositoryPort,
    private val pushPort: PushNotificationPort,
) {
    suspend operator fun invoke(routeId: Int, driverId: Int, targetStatus: RouteStatus): TripRoute {
        val existing = routeRepo.findById(routeId)
            ?: throw NotFoundException("Ruta #$routeId no encontrada", code = "ROUTE_NOT_FOUND")

        if (existing.driverId != driverId) {
            throw AuthorizationException("Solo el conductor propietario puede actualizar esta ruta")
        }

        validateTransition(existing.status, targetStatus)
        val updated = routeRepo.updateStatus(routeId, targetStatus)

        if (targetStatus == RouteStatus.IN_PROGRESS || targetStatus == RouteStatus.CANCELLED) {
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

    private suspend fun notifyPassengers(route: TripRoute, status: RouteStatus) = coroutineScope {
        val bookings = bookingRepo.findActiveBookingsByRouteId(route.id)
        val (title, body, eventType) = if (status == RouteStatus.IN_PROGRESS) {
            Triple(
                "¡Tu viaje ha iniciado!",
                "${route.driverName} salió hacia ${route.destinationName}. Prepárate en tu punto de abordaje.",
                "TRIP_STARTED",
            )
        } else {
            Triple(
                "Viaje cancelado por el conductor",
                "La ruta ${route.originName} -> ${route.destinationName} fue cancelada (no se realizaron cargos).",
                "TRIP_CANCELLED",
            )
        }

        bookings.map { booking ->
            async {
                val passenger = userRepo.findById(booking.passengerId)
                val token = passenger?.fcmToken
                if (!token.isNullOrBlank()) {
                    pushPort.sendToDevice(
                        fcmToken = token,
                        title = title,
                        body = body,
                        data = mapOf(
                            "eventType" to eventType,
                            "routeId" to route.id.toString(),
                            "bookingId" to booking.id.toString(),
                        ),
                    )
                }
            }
        }.awaitAll()
    }
}
