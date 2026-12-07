package com.upchiapas.komonbe.application.booking

import com.upchiapas.komonbe.domain.exception.ValidationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

internal data class ParsedCodiQr(
    val reference: String,
    val signature: String?,
)

/**
 * Shared parser for KomonBe forward payment (`KMB-...`) and refund (`RMB-...`) CoDi QR payloads.
 */
internal object CodiQrPayloadParser {
    fun parse(rawPayload: String): ParsedCodiQr {
        val trimmed = rawPayload.trim()
        if (trimmed.isBlank()) {
            throw ValidationException("El código QR escaneado está vacío", code = "INVALID_CODI_QR")
        }

        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            val uri = runCatching { URI(trimmed) }.getOrNull()
                ?: throw ValidationException("URL de QR CoDi inválida", code = "INVALID_CODI_QR")
            val params = uri.rawQuery.orEmpty()
                .split("&")
                .mapNotNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) null else {
                        val k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8)
                        val v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8)
                        k to v
                    }
                }
                .toMap()
            val ref = params["ref"]?.trim()?.takeIf { it.isNotBlank() }
                ?: throw ValidationException("El QR CoDi no contiene referencia", code = "INVALID_CODI_QR")
            return ParsedCodiQr(
                reference = ref,
                signature = params["sig"]?.trim()?.takeIf { it.isNotBlank() },
            )
        }

        if (trimmed.startsWith("{")) {
            val jsonObj = runCatching { Json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
                ?: throw ValidationException("JSON CoDi malformado", code = "INVALID_CODI_QR")
            val ref = jsonObj["REF"]?.jsonPrimitive?.content
                ?: jsonObj["ref"]?.jsonPrimitive?.content
                ?: jsonObj["codiReference"]?.jsonPrimitive?.content
                ?: jsonObj["refundReference"]?.jsonPrimitive?.content
                ?: throw ValidationException("El payload JSON no contiene referencia REF", code = "INVALID_CODI_QR")
            return ParsedCodiQr(reference = ref.trim(), signature = null)
        }

        if (trimmed.startsWith("KMB-", ignoreCase = true) || trimmed.startsWith("RMB-", ignoreCase = true)) {
            return ParsedCodiQr(reference = trimmed, signature = null)
        }

        throw ValidationException("Código QR no reconocido como orden CoDi de KomonBe", code = "INVALID_CODI_QR")
    }
}
