package com.upchiapas.komonbe.infrastructure.inbound.http.routes

import com.upchiapas.komonbe.application.device.RegisterDeviceUseCase
import com.upchiapas.komonbe.application.device.UnregisterDeviceUseCase
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.DeviceRegistrationResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterDeviceRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UnregisterDeviceResponseDto
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * Registers JWT-authenticated push device lifecycle endpoints under /api/v1/devices.
 */
fun Route.deviceProtectedRoutes(
    registerDevice: RegisterDeviceUseCase,
    unregisterDevice: UnregisterDeviceUseCase,
) {
    route("/api/v1/devices") {
        post {
            val request = call.receive<RegisterDeviceRequestDto>()
            val reg = registerDevice(
                userId = call.userId(),
                deviceToken = request.deviceToken,
                platform = request.platform,
                deviceName = request.deviceName,
            )
            call.respond(
                HttpStatusCode.Created,
                DeviceRegistrationResponseDto(
                    id = reg.id,
                    userId = reg.userId,
                    platform = reg.platform,
                    deviceName = reg.deviceName,
                    active = reg.active,
                    updatedAt = reg.updatedAt.toString(),
                ),
            )
        }

        delete {
            val count = unregisterDevice(call.userId())
            call.respond(
                HttpStatusCode.OK,
                UnregisterDeviceResponseDto(
                    deactivatedCount = count,
                    unregistered = true,
                ),
            )
        }
    }
}
