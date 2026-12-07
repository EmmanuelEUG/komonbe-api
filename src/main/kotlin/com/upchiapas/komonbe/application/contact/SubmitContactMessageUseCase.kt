package com.upchiapas.komonbe.application.contact

import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.ContactCategory
import com.upchiapas.komonbe.domain.model.ContactMessage
import com.upchiapas.komonbe.domain.port.ContactRepositoryPort

private val CONTACT_EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

/**
 * Validates and persists a user support/contact message from the Contáctame screen.
 */
class SubmitContactMessageUseCase(
    private val contactRepo: ContactRepositoryPort,
) {
    suspend operator fun invoke(
        userId: Int?,
        name: String,
        email: String,
        subject: String,
        message: String,
        categoryRaw: String?,
    ): ContactMessage {
        val cleanName = name.trim()
        val cleanEmail = email.trim().lowercase()
        val cleanSubject = subject.trim()
        val cleanMessage = message.trim()

        val fieldErrors = linkedMapOf<String, String>()
        if (cleanName.length < 3) {
            fieldErrors["name"] = "Ingresa tu nombre completo (mínimo 3 caracteres)"
        }
        if (!CONTACT_EMAIL_REGEX.matches(cleanEmail)) {
            fieldErrors["email"] = "Ingresa un correo electrónico válido"
        }
        if (cleanSubject.length < 4) {
            fieldErrors["subject"] = "El asunto debe tener al menos 4 caracteres"
        }
        if (cleanMessage.length < 10) {
            fieldErrors["message"] = "Describe tu consulta o reporte (mínimo 10 caracteres)"
        }

        if (fieldErrors.isNotEmpty()) {
            throw ValidationException(
                message = "Revisa los campos del formulario de contacto",
                fieldErrors = fieldErrors,
            )
        }

        val category = ContactCategory.entries.firstOrNull {
            it.name.equals(categoryRaw?.trim(), ignoreCase = true)
        } ?: ContactCategory.SOPORTE

        return contactRepo.save(
            ContactMessage(
                userId = userId,
                name = cleanName,
                email = cleanEmail,
                subject = cleanSubject,
                message = cleanMessage,
                category = category,
            ),
        )
    }
}
