package com.upchiapas.komonbe.infrastructure.inbound.http.dto

import kotlinx.serialization.Serializable

@Serializable
data class CreateContactMessageRequestDto(
    val name: String,
    val email: String,
    val subject: String,
    val message: String,
    val category: String = "SOPORTE",
)

@Serializable
data class ContactSupportChannelsDto(
    val email: String = "soporte@komonbe.mx",
    val phone: String = "+529611234567",
    val whatsappNumber: String = "529611234567",
)

@Serializable
data class ContactMessageResponseDto(
    val id: Int,
    val name: String,
    val email: String,
    val subject: String,
    val message: String,
    val category: String,
    val createdAt: String,
    val supportChannels: ContactSupportChannelsDto = ContactSupportChannelsDto(),
)

@Serializable
data class RegisterDeviceRequestDto(
    val deviceToken: String,
    val platform: String = "ANDROID",
    val deviceName: String = "Android Device",
)

@Serializable
data class DeviceRegistrationResponseDto(
    val id: Int,
    val userId: Int,
    val platform: String,
    val deviceName: String,
    val active: Boolean,
    val updatedAt: String,
)

@Serializable
data class UnregisterDeviceResponseDto(
    val deactivatedCount: Int,
    val unregistered: Boolean,
)
