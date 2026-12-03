package com.upchiapas.komonbe.infrastructure.inbound.http.dto

import kotlinx.serialization.Serializable

/**
 * Standard API error envelope mapped across all 4xx and 5xx HTTP responses.
 */
@Serializable
data class ErrorResponseDto(
    val code: String,
    val message: String,
    val timestamp: String,
    val fieldErrors: Map<String, String> = emptyMap(),
)

/**
 * Health-check payload exposing runtime storage and payment provider status.
 */
@Serializable
data class HealthResponseDto(
    val status: String,
    val service: String,
    val version: String,
    val storageMode: String,
    val googleMapsConfigured: Boolean,
    val apiPeyConfigured: Boolean,
    val firebaseConfigured: Boolean,
    val webSocketEnabled: Boolean = true,
)
