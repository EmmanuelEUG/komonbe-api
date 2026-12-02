package com.upchiapas.komonbe.application.booking

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort

/**
 * Lists all bookings (RESERVED, PENDING_PAYMENT, PAID, CANCELLED) belonging to the passenger.
 */
class GetPassengerBookingsUseCase(
    private val userRepo: UserRepositoryPort,
    private val bookingRepo: BookingRepositoryPort,
) {
    suspend operator fun invoke(passengerId: Int): List<Booking> {
        val user = userRepo.findById(passengerId)
            ?: throw AuthorizationException("Usuario no encontrado")
        if (user.role != UserRole.PASSENGER) {
            throw AuthorizationException("Solo los pasajeros pueden consultar sus reservas")
        }
        return bookingRepo.findByPassengerId(passengerId)
    }
}
