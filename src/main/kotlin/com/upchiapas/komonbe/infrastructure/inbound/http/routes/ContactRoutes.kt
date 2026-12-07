package com.upchiapas.komonbe.infrastructure.inbound.http.routes

import com.upchiapas.komonbe.application.contact.GetMyContactMessagesUseCase
import com.upchiapas.komonbe.application.contact.SubmitContactMessageUseCase
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.ContactMessageResponseDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateContactMessageRequestDto
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

private fun com.upchiapas.komonbe.domain.model.ContactMessage.toResponseDto() = ContactMessageResponseDto(
    id = id,
    name = name,
    email = email,
    subject = subject,
    message = message,
    category = category.name,
    createdAt = createdAt.toString(),
)

/**
 * Registers public support / Contáctame message submission endpoint under /api/v1/contact.
 */
fun Route.contactPublicRoutes(
    submitContactMessage: SubmitContactMessageUseCase,
) {
    route("/api/v1/contact") {
        post {
            val request = call.receive<CreateContactMessageRequestDto>()
            val saved = submitContactMessage(
                userId = null,
                name = request.name,
                email = request.email,
                subject = request.subject,
                message = request.message,
                categoryRaw = request.category,
            )
            call.respond(HttpStatusCode.Created, saved.toResponseDto())
        }
    }
}

/**
 * Registers JWT-authenticated endpoints to view or submit authenticated Contáctame tickets.
 */
fun Route.contactProtectedRoutes(
    submitContactMessage: SubmitContactMessageUseCase,
    getMyContactMessages: GetMyContactMessagesUseCase,
) {
    route("/api/v1/contact") {
        get("/mine") {
            val list = getMyContactMessages(call.userId()).map { it.toResponseDto() }
            call.respond(HttpStatusCode.OK, list)
        }

        post("/authenticated") {
            val request = call.receive<CreateContactMessageRequestDto>()
            val saved = submitContactMessage(
                userId = call.userId(),
                name = request.name,
                email = request.email,
                subject = request.subject,
                message = request.message,
                categoryRaw = request.category,
            )
            call.respond(HttpStatusCode.Created, saved.toResponseDto())
        }
    }
}
