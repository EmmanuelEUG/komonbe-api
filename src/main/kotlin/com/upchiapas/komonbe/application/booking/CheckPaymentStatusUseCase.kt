package com.upchiapas.komonbe.application.booking

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.exception.NotFoundException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort

/**
 * Checks the persisted payment status on demand for either the driver or passenger without WebSockets.
 */
class CheckPaymentStatusUseCase(
    private val bookingRepo: BookingRepositoryPort,
) {
    suspend operator fun invoke(bookingId: Int, requesterId: Int): Booking {
        val booking = bookingRepo.findById(bookingId)
            ?: throw NotFoundException("Reserva #$bookingId no encontrada", code = "BOOKING_NOT_FOUND")

        if (booking.driverId != requesterId && booking.passengerId != requesterId) {
            throw AuthorizationException("No tienes permiso para consultar el estado de pago de esta reserva")
        }

        return booking
    }
}
