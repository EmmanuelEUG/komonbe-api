package com.upchiapas.komonbe.application.booking

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.PushNotificationPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import java.util.Locale

/**
 * Reserves one seat for a passenger sub-segment without prepayment (status RESERVED),
 * atomically decrementing route seats and notifying the driver via FCM push.
 */
class ReserveSeatUseCase(
    private val userRepo: UserRepositoryPort,
    private val bookingRepo: BookingRepositoryPort,
    private val pushPort: PushNotificationPort,
) {
    suspend operator fun invoke(
        passengerId: Int,
        routeId: Int,
        pickup: GeoPoint,
        dropoff: GeoPoint,
        pickupLabel: String? = null,
        dropoffLabel: String? = null,
    ): Booking {
        val passenger = userRepo.findById(passengerId)
            ?: throw AuthorizationException("Usuario no encontrado")
        if (passenger.role != UserRole.PASSENGER) {
            throw AuthorizationException("Solo los pasajeros pueden reservar asientos")
        }

        val resolvedPickupLabel = pickupLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: String.format(Locale.US, "Subida (%.4f, %.4f)", pickup.lat, pickup.lng)
        val resolvedDropoffLabel = dropoffLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: String.format(Locale.US, "Descenso (%.4f, %.4f)", dropoff.lat, dropoff.lng)

        val booking = bookingRepo.createAtomicBooking(
            routeId = routeId,
            passengerId = passengerId,
            pickup = pickup,
            dropoff = dropoff,
            pickupLabel = resolvedPickupLabel,
            dropoffLabel = resolvedDropoffLabel,
        )

        val driver = userRepo.findById(booking.driverId)
        val driverToken = driver?.fcmToken
        if (!driverToken.isNullOrBlank()) {
            val amountStr = String.format(Locale.US, "%.2f", booking.amount)
            val subKmStr = String.format(Locale.US, "%.1f", booking.subDistanceKm())
            pushPort.sendToDevice(
                fcmToken = driverToken,
                title = "¡Nuevo pasajero reservó asiento!",
                body = "${booking.passengerName} abordará en tu ruta ($subKmStr km • \$$amountStr al subir).",
                data = mapOf(
                    "eventType" to "NEW_BOOKING_RESERVED",
                    "routeId" to booking.routeId.toString(),
                    "bookingId" to booking.id.toString(),
                    "amount" to amountStr,
                ),
            )
        }

        return booking
    }
}
