package com.upchiapas.komonbe.infrastructure.outbound.security

import com.upchiapas.komonbe.domain.port.PasswordHasherPort
import org.mindrot.jbcrypt.BCrypt

/**
 * BCrypt implementation of PasswordHasherPort with cost factor 10.
 */
class BCryptPasswordHasher : PasswordHasherPort {
    override fun hash(rawPassword: String): String = BCrypt.hashpw(rawPassword, BCrypt.gensalt(10))

    override fun verify(rawPassword: String, passwordHash: String): Boolean =
        runCatching { BCrypt.checkpw(rawPassword, passwordHash) }.getOrDefault(false)
}
