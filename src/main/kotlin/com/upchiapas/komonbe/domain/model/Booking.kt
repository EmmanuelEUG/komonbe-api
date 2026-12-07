package com.upchiapas.komonbe.domain.model

import java.time.Instant

/**
 * Lifecycle states of a passenger booking and its CoDi payment upon boarding.
 */
enum class BookingStatus {
    RESERVED,
    PENDING_PAYMENT,
    PAID,
    REFUND_PENDING,
    REFUNDED,
    FAILED,
    CANCELLED,
}

/**
 * Sub-segment seat reservation created without prepayment and settled via driver-side CoDi QR.
 */
data class Booking(
    val id: Int = 0,
    val routeId: Int,
    val passengerId: Int,
    val passengerName: String,
    val driverId: Int,
    val driverName: String,
    val vehicleLabel: String,
    val pickupPoint: GeoPoint,
    val dropoffPoint: GeoPoint,
    val pickupLabel: String,
    val dropoffLabel: String,
    val subDistanceMeters: Int,
    val driverContribution: Double,
    val serviceFee: Double,
    val amount: Double,
    val status: BookingStatus = BookingStatus.RESERVED,
    val codiReference: String? = null,
    val codiQrPayload: String? = null,
    val refundReference: String? = null,
    val refundQrPayload: String? = null,
    val providerTransactionId: String? = null,
    val estimatedPickupTime: Instant,
    val estimatedDropoffTime: Instant,
    val createdAt: Instant = Instant.now(),
    val paidAt: Instant? = null,
    val refundedAt: Instant? = null,
) {
    /** Exact distance traveled by the passenger formatted in kilometers rounded to 2 decimals. */
    fun subDistanceKm(): Double = kotlin.math.round((subDistanceMeters / 1000.0) * 100.0) / 100.0
}

/**
 * CoDi QR charge issued on the driver's device through the payment gateway.
 */
data class CodiCharge(
    val codiReference: String,
    val qrPayload: String,
    val paymentProvider: String,
    val expiresAt: Instant,
)

/**
 * Result returned after processing an asynchronous CoDi webhook notification.
 */
data class BookingConfirmation(
    val bookingId: Int,
    val routeId: Int,
    val status: BookingStatus,
    val paidAt: Instant?,
    val passengerName: String,
    val amountPaid: Double,
    val driverNotified: Boolean,
    val passengerNotified: Boolean,
)
