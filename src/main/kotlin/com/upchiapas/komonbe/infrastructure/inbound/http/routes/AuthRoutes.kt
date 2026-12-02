package com.upchiapas.komonbe.infrastructure.inbound.http.routes

import com.upchiapas.komonbe.application.auth.GetUserProfileUseCase
import com.upchiapas.komonbe.application.auth.LoginUserUseCase
import com.upchiapas.komonbe.application.auth.RegisterUserUseCase
import com.upchiapas.komonbe.application.auth.UpdateFcmTokenUseCase
import com.upchiapas.komonbe.application.auth.UpdateVehicleUseCase
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.LoginRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RegisterVehicleRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UpdateFcmTokenRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UpdateFcmTokenResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toCommand
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toDto
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toProfileResponse
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

/**
 * Registers public authentication endpoints under /api/v1/auth.
 */
fun Route.authPublicRoutes(
    registerUser: RegisterUserUseCase,
    loginUser: LoginUserUseCase,
) {
    route("/api/v1/auth") {
        post("/register") {
            val request = call.receive<RegisterRequestDto>()
            val result = registerUser(request.toCommand())
            call.respond(HttpStatusCode.Created, result.toResponse())
        }

        post("/login") {
            val request = call.receive<LoginRequestDto>()
            val result = loginUser(request.email, request.password)
            call.respond(HttpStatusCode.OK, result.toResponse())
        }
    }
}

/**
 * Registers JWT-authenticated profile, vehicle, and FCM token endpoints under /api/v1/users.
 */
fun Route.userProtectedRoutes(
    getUserProfile: GetUserProfileUseCase,
    updateVehicle: UpdateVehicleUseCase,
    updateFcmToken: UpdateFcmTokenUseCase,
) {
    route("/api/v1/users") {
        get("/me") {
            val profile = getUserProfile(call.userId())
            call.respond(HttpStatusCode.OK, profile.toProfileResponse())
        }

        put("/vehicle") {
            val request = call.receive<RegisterVehicleRequestDto>()
            val updated = updateVehicle(call.userId(), request.toCommand())
            call.respond(HttpStatusCode.OK, updated.toDto())
        }

        put("/fcm-token") {
            val request = call.receive<UpdateFcmTokenRequestDto>()
            updateFcmToken(call.userId(), request.fcmToken)
            call.respond(HttpStatusCode.OK, UpdateFcmTokenResponseDto(updated = true))
        }
    }
}
