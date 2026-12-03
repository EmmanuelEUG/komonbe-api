package com.upchiapas.komonbe.application.booking

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.RealtimeNotification
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.NoOpRealtimeEventPort
import com.upchiapas.komonbe.domain.port.PushNotificationPort
import com.upchiapas.komonbe.domain.port.RealtimeEventPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Cancels a RESERVED seat before boarding without bank refunds, restoring seat inventory atomically.
 */
class CancelReservationUseCase(
    private val userRepo: UserRepositoryPort,
    private val bookingRepo: BookingRepositoryPort,
    private val pushPort: PushNotificationPort,
    private val realtimePort: RealtimeEventPort = NoOpRealtimeEventPort,
) {
    suspend operator fun invoke(bookingId: Int, passengerId: Int): Booking {
        val user = userRepo.findById(passengerId)
            ?: throw AuthorizationException("Usuario no encontrado")
        if (user.role != UserRole.PASSENGER) {
            throw AuthorizationException("Solo el pasajero propietario puede cancelar su reserva")
        }

        val cancelled = bookingRepo.cancelAtomicBooking(bookingId, passengerId)

        val title = "Reserva cancelada"
        val body = "${cancelled.passengerName} liberó su asiento en la ruta #${cancelled.routeId}."
        val eventData = mapOf(
            "eventType" to "BOOKING_CANCELLED",
            "routeId" to cancelled.routeId.toString(),
            "bookingId" to cancelled.id.toString(),
        )

        realtimePort.sendNotificationToUser(
            userId = cancelled.driverId,
            notification = RealtimeNotification(
                eventType = "BOOKING_CANCELLED",
                title = title,
                body = body,
                routeId = cancelled.routeId,
                bookingId = cancelled.id,
                data = eventData,
            ),
        )

        val driverToken = userRepo.findById(cancelled.driverId)?.fcmToken
        if (!driverToken.isNullOrBlank()) {
            pushPort.sendToDevice(
                fcmToken = driverToken,
                title = title,
                body = body,
                data = eventData,
            )
        }

        return cancelled
    }
}
