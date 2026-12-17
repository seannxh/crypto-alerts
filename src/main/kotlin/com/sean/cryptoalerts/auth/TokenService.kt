package com.sean.cryptoalerts.auth

import org.springframework.beans.factory.annotation.Value
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

data class AccessToken(val value: String, val expiresInSeconds: Long)

/**
 * Creates the signed token a user sends with every request.
 *
 * The token holds the user's id, who issued it and when it expires, and carries a
 * signature, so the app can trust it without looking anything up. The cost is that a
 * token can't be taken back before it expires.
 */
@Service
class TokenService(
    private val encoder: JwtEncoder,
    private val clock: Clock,
    @Value("\${auth.token-ttl-minutes}") ttlMinutes: Long,
) {

    private val lifetime = Duration.ofMinutes(ttlMinutes)

    fun issue(userId: String): AccessToken {
        val now = clock.instant()
        val claims = JwtClaimsSet.builder()
            .issuer(ISSUER)
            .subject(userId)
            .issuedAt(now)
            .expiresAt(now.plus(lifetime))
            .build()
        val header = JwsHeader.with(MacAlgorithm.HS256).build()

        val token = encoder.encode(JwtEncoderParameters.from(header, claims)).tokenValue
        return AccessToken(token, lifetime.seconds)
    }

    companion object {
        const val ISSUER = "crypto-alerts"
    }
}
