package com.upchiapas.komonbe.infrastructure.outbound.payments

import com.upchiapas.komonbe.domain.exception.ExternalGatewayException
import com.upchiapas.komonbe.domain.model.CodiCharge
import com.upchiapas.komonbe.domain.port.CodiPaymentPort
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Serializable
private data class PeyChargeRequest(
    val amount: Double,
    val currency: String = "MXN",
    val reference: String,
    val description: String,
    @SerialName("webhook_url") val webhookUrl: String,
)

@Serializable
private data class PeyChargeResponse(
    @SerialName("charge_id") val chargeId: String? = null,
    val reference: String? = null,
    @SerialName("qr_string") val qrString: String? = null,
    @SerialName("qr_payload") val qrPayload: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
)

@Serializable
private data class BanxicoLocalQrPayload(
    @SerialName("TYP") val typ: Int = 20,
    @SerialName("CRY") val cry: String = "MXN",
    @SerialName("AMO") val amo: Double,
    @SerialName("DES") val des: String,
    @SerialName("REF") val ref: String,
)

/**
 * CoDi payment adapter integrating api.pey (test or production environment determined by PEY_BASE_URL/PEY_API_KEY).
 * When PEY_API_KEY is empty in sandbox/development, generates a signed interactive CoDi Sandbox checkout URL
 * hosted by the KomonBe API so scanning the QR from a passenger phone or camera activates real payment settlement.
 */
class PeyCodiAdapter(
    private val httpClient: HttpClient,
    private val baseUrl: String,
    private val apiKey: String,
    private val webhookSecret: String,
    private val publicBaseUrl: String,
    private val sandboxSigningSecret: String = webhookSecret.ifBlank { "komonbe-sandbox-hmac-default" },
) : CodiPaymentPort {
    private val logger = LoggerFactory.getLogger(PeyCodiAdapter::class.java)
    private val compactJson = Json { encodeDefaults = true }

    override fun isSandboxMode(): Boolean = apiKey.isBlank()

    override fun generateSandboxSignature(codiReference: String): String =
        hmacSha256Hex(sandboxSigningSecret, "codi-sandbox:$codiReference")

    override fun verifySandboxSignature(codiReference: String, signature: String?): Boolean {
        val provided = signature?.trim()?.takeIf { it.isNotBlank() } ?: return false
        val expected = generateSandboxSignature(codiReference)
        return MessageDigest.isEqual(
            expected.lowercase().toByteArray(Charsets.UTF_8),
            provided.lowercase().toByteArray(Charsets.UTF_8),
        )
    }

    override suspend fun createQrCharge(
        bookingId: Int,
        routeId: Int,
        codiReference: String,
        amountMxn: Double,
        description: String,
    ): CodiCharge = createChargeInternal(
        reference = codiReference,
        amountMxn = amountMxn,
        description = description,
        sandboxPath = "/sandbox/codi/pay",
    )

    override suspend fun createRefundQrCharge(
        bookingId: Int,
        routeId: Int,
        refundReference: String,
        amountMxn: Double,
        description: String,
    ): CodiCharge = createChargeInternal(
        reference = refundReference,
        amountMxn = amountMxn,
        description = description,
        sandboxPath = "/sandbox/codi/refund",
    )

    private suspend fun createChargeInternal(
        reference: String,
        amountMxn: Double,
        description: String,
        sandboxPath: String,
    ): CodiCharge {
        if (apiKey.isBlank()) {
            logger.info("PEY_API_KEY no configurada; generando QR CoDi Sandbox interactivo para ref={}", reference)
            val encodedRef = URLEncoder.encode(reference, StandardCharsets.UTF_8)
            val sig = generateSandboxSignature(reference)
            val normalizedPublic = publicBaseUrl.trimEnd('/')
            val sandboxCheckoutUrl = "$normalizedPublic$sandboxPath?ref=$encodedRef&sig=$sig"
            return CodiCharge(
                codiReference = reference,
                qrPayload = sandboxCheckoutUrl,
                paymentProvider = "api.pey",
                expiresAt = Instant.now().plusSeconds(600),
            )
        }

        val normalizedBase = baseUrl.trimEnd('/')
        val webhookUrl = "${publicBaseUrl.trimEnd('/')}/api/v1/payments/codi-webhook"

        val response = try {
            httpClient.post("$normalizedBase/v1/codi/charges") {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(
                    PeyChargeRequest(
                        amount = amountMxn,
                        reference = reference,
                        description = description,
                        webhookUrl = webhookUrl,
                    ),
                )
            }
        } catch (ex: Exception) {
            throw ExternalGatewayException("Error de conexión con api.pey: ${ex.message}")
        }

        if (!response.status.isSuccess()) {
            throw ExternalGatewayException("api.pey respondió con código ${response.status.value}")
        }

        val body = response.body<PeyChargeResponse>()
        val qr = body.qrString ?: body.qrPayload
            ?: compactJson.encodeToString(BanxicoLocalQrPayload(amo = amountMxn, des = description, ref = reference))

        val expires = body.expiresAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
            ?: Instant.now().plusSeconds(600)

        return CodiCharge(
            codiReference = body.reference ?: reference,
            qrPayload = qr,
            paymentProvider = "api.pey",
            expiresAt = expires,
        )
    }

    override fun verifyWebhookSignature(rawBody: String, signatureHeader: String?): Boolean {
        if (webhookSecret.isBlank()) {
            return true
        }
        val provided = signatureHeader?.trim()?.removePrefix("sha256=") ?: return false
        val digestHex = hmacSha256Hex(webhookSecret, rawBody)

        return MessageDigest.isEqual(
            digestHex.lowercase().toByteArray(Charsets.UTF_8),
            provided.lowercase().toByteArray(Charsets.UTF_8),
        )
    }

    private fun hmacSha256Hex(secret: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
