package com.sean.cryptoalerts.auth

import com.nimbusds.jose.jwk.source.ImmutableSecret
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.Customizer
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.security.web.SecurityFilterChain
import java.security.SecureRandom
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@Configuration
@EnableWebSecurity
class SecurityConfig {

    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Everything needs a valid token except registering, logging in and the health check.
     * Spring checks the token's signature and expiry before any controller runs.
     *
     * "/error" must stay open. Spring renders every error response, such as a 400 or 409, by
     * forwarding to that path. If it needed a token, a caller who is not logged in would always
     * see 401 instead of the real error.
     */
    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain = http
        // CSRF attacks rely on the browser sending a cookie automatically. We use no cookies,
        // only a token the client adds itself, so there is nothing for CSRF to abuse.
        .csrf { it.disable() }
        .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
        .authorizeHttpRequests {
            it.requestMatchers("/api/auth/**", "/actuator/health", "/actuator/health/**", "/error").permitAll()
                .anyRequest().authenticated()
        }
        .oauth2ResourceServer { it.jwt(Customizer.withDefaults()) }
        .build()

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    /**
     * The secret that signs tokens. It comes from the JWT_SECRET environment variable and is
     * never written in the code. If it is missing, a random one is made for this run only.
     */
    @Bean
    fun jwtSecretKey(@Value("\${auth.jwt-secret:}") secret: String): SecretKey {
        val bytes = if (secret.isBlank()) {
            log.warn(
                "JWT_SECRET is not set, so a random secret is being used. Everyone is logged out " +
                    "when the app restarts, and a second copy of the app would reject this copy's tokens. " +
                    "Set JWT_SECRET to at least 32 characters for anything beyond local use.",
            )
            ByteArray(32).also { SecureRandom().nextBytes(it) }
        } else {
            secret.toByteArray().also {
                require(it.size >= 32) { "JWT_SECRET must be at least 32 characters long" }
            }
        }
        return SecretKeySpec(bytes, "HmacSHA256")
    }

    @Bean
    fun jwtEncoder(key: SecretKey): JwtEncoder = NimbusJwtEncoder(ImmutableSecret(key))

    @Bean
    fun jwtDecoder(key: SecretKey): JwtDecoder =
        NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build().apply {
            // Besides the signature and expiry, only accept tokens that this app issued.
            setJwtValidator(JwtValidators.createDefaultWithIssuer(TokenService.ISSUER))
        }
}
