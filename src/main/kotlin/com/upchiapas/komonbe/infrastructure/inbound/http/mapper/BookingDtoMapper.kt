package com.upchiapas.komonbe.infrastructure.inbound.http.mapper

import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.BookingConfirmation
import com.upchiapas.komonbe.domain.model.CodiCharge
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.BookingConfirmationDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.BookingDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CodiOrderResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.PaymentStatusResponseDto

fun Booking.toResponse(): BookingDto = BookingDto(
    bookingId = id,
    routeId = routeId,
    subDistanceKm = subDistanceKm(),
    amount = amount,
    driverContribution = driverContribution,
    serviceFee = serviceFee,
    status = status.name,
    driverName = driverName,
    vehicleLabel = vehicleLabel,
    estimatedPickupTime = estimatedPickupTime.toString(),
    estimatedDropoffTime = estimatedDropoffTime.toString(),
    pickupLat = pickupPoint.lat,
    pickupLng = pickupPoint.lng,
    dropoffLat = dropoffPoint.lat,
    dropoffLng = dropoffPoint.lng,
    codiReference = codiReference,
    refundReference = refundReference,
    refundQrPayload = refundQrPayload,
)

fun Pair<Booking, CodiCharge>.toCodiOrderResponse(): CodiOrderResponseDto {
    val (booking, charge) = this
    return CodiOrderResponseDto(
        bookingId = booking.id,
        routeId = booking.routeId,
        passengerName = booking.passengerName,
        subDistanceKm = booking.subDistanceKm(),
        codiReference = charge.codiReference,
        qrPayload = charge.qrPayload,
        amount = booking.amount,
        driverContribution = booking.driverContribution,
        serviceFee = booking.serviceFee,
        status = booking.status.name,
        paymentProvider = charge.paymentProvider,
        expiresAt = charge.expiresAt.toString(),
    )
}

fun Booking.toPaymentStatusResponse(): PaymentStatusResponseDto = PaymentStatusResponseDto(
    bookingId = id,
    codiReference = codiReference,
    status = status.name,
    paidAt = paidAt?.toString(),
)

fun BookingConfirmation.toResponse(): BookingConfirmationDto = BookingConfirmationDto(
    bookingId = bookingId,
    routeId = routeId,
    status = status.name,
    paidAt = paidAt?.toString(),
    passengerName = passengerName,
    amountPaid = amountPaid,
    driverNotified = driverNotified,
    passengerNotified = passengerNotified,
)
