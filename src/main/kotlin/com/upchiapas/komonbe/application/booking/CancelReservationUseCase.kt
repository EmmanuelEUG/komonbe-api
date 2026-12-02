package com.upchiapas.komonbe.application.booking

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.PushNotificationPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Cancels a RESERVED seat before boarding without bank refunds, restoring seat inventory atomically.
 */
class CancelReservationUseCase(
    private val userRepo: UserRepositoryPort,
    private val bookingRepo: BookingRepositoryPort,
    private val pushPort: PushNotificationPort,
) {
    suspend operator fun invoke(bookingId: Int, passengerId: Int): Booking {
        val user = userRepo.findById(passengerId)
            ?: throw AuthorizationException("Usuario no encontrado")
        if (user.role != UserRole.PASSENGER) {
            throw AuthorizationException("Solo el pasajero propietario puede cancelar su reserva")
        }

        val cancelled = bookingRepo.cancelAtomicBooking(bookingId, passengerId)

        val driver = userRepo.findById(cancelled.driverId)
        val driverToken = driver?.fcmToken
        if (!driverToken.isNullOrBlank()) {
            pushPort.sendToDevice(
                fcmToken = driverToken,
                title = "Reserva cancelada",
                body = "${cancelled.passengerName} liberó su asiento en la ruta #${cancelled.routeId}.",
                data = mapOf(
                    "eventType" to "BOOKING_CANCELLED",
                    "routeId" to cancelled.routeId.toString(),
                    "bookingId" to cancelled.id.toString(),
                ),
            )
        }

        return cancelled
    }
}
