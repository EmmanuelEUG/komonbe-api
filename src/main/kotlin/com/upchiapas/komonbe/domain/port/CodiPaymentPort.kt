package com.upchiapas.komonbe.domain.port

import com.upchiapas.komonbe.domain.model.CodiCharge

/**
 * Outbound payment gateway port for issuing CoDi QR orders and validating webhook signatures.
 */
interface CodiPaymentPort {
    suspend fun createQrCharge(
        bookingId: Int,
        routeId: Int,
        codiReference: String,
        amountMxn: Double,
        description: String,
    ): CodiCharge

    suspend fun createRefundQrCharge(
        bookingId: Int,
        routeId: Int,
        refundReference: String,
        amountMxn: Double,
        description: String,
    ): CodiCharge = createQrCharge(bookingId, routeId, refundReference, amountMxn, description)

    fun verifyWebhookSignature(rawBody: String, signatureHeader: String?): Boolean

    fun isSandboxMode(): Boolean = true

    fun generateSandboxSignature(codiReference: String): String = ""

    fun verifySandboxSignature(codiReference: String, signature: String?): Boolean = true
}
