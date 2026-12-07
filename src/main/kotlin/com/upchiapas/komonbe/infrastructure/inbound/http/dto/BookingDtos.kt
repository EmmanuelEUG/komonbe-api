package com.upchiapas.komonbe.infrastructure.inbound.http.dto

import kotlinx.serialization.Serializable

@Serializable
data class CreateBookingRequestDto(
    val routeId: Int,
    val pickupLat: Double,
    val pickupLng: Double,
    val dropoffLat: Double,
    val dropoffLng: Double,
    val pickupLabel: String? = null,
    val dropoffLabel: String? = null,
)

@Serializable
data class BookingDto(
    val bookingId: Int,
    val routeId: Int,
    val subDistanceKm: Double,
    val amount: Double,
    val driverContribution: Double,
    val serviceFee: Double,
    val status: String,
    val driverName: String,
    val vehicleLabel: String,
    val estimatedPickupTime: String,
    val estimatedDropoffTime: String,
    val pickupLat: Double? = null,
    val pickupLng: Double? = null,
    val dropoffLat: Double? = null,
    val dropoffLng: Double? = null,
    val codiReference: String? = null,
    val refundReference: String? = null,
    val refundQrPayload: String? = null,
)

@Serializable
data class CodiOrderResponseDto(
    val bookingId: Int,
    val routeId: Int,
    val passengerName: String,
    val subDistanceKm: Double,
    val codiReference: String,
    val qrPayload: String,
    val amount: Double,
    val driverContribution: Double,
    val serviceFee: Double,
    val status: String,
    val paymentProvider: String,
    val expiresAt: String,
)

@Serializable
data class PaymentStatusResponseDto(
    val bookingId: Int,
    val codiReference: String? = null,
    val status: String,
    val paidAt: String? = null,
)

@Serializable
data class CodiWebhookRequestDto(
    val codiReference: String,
    val paymentStatus: String,
    val providerTransactionId: String? = null,
)

@Serializable
data class PayCodiQrRequestDto(
    val qrPayload: String,
)

@Serializable
data class BookingConfirmationDto(
    val bookingId: Int,
    val routeId: Int,
    val status: String,
    val paidAt: String? = null,
    val passengerName: String,
    val amountPaid: Double,
    val driverNotified: Boolean,
    val passengerNotified: Boolean,
)
