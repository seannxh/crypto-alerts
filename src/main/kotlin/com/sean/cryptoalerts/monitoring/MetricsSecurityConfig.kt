package com.sean.cryptoalerts.monitoring

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.security.config.Customizer
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.core.userdetails.User
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.provisioning.InMemoryUserDetailsManager
import org.springframework.security.web.SecurityFilterChain

/**
 * Locks /actuator/prometheus with HTTP Basic, in a security chain of its own.
 *
 * The normal chain (see SecurityConfig) wants a session cookie, and Prometheus cannot log in
 * that way. It can send a username and password with every scrape, so this chain checks those.
 * It is a separate chain so the login rules for the rest of the app stay exactly as they are.
 *
 * The credentials come from the METRICS_USER and METRICS_PASSWORD environment variables, and
 * there is no default for either. If one is missing the endpoint is closed to everybody, because
 * a metrics page that anyone can read leaks how the app is used.
 */
@Configuration
class MetricsSecurityConfig {

    // Spring tries the chains in order and uses the first whose matcher fits the request. @Order(1)
    // puts this one in front of the main chain, which matches every path.
    @Bean
    @Order(1)
    fun metricsSecurityFilterChain(
        http: HttpSecurity,
        passwordEncoder: PasswordEncoder,
        @Value("\${metrics.user:}") user: String,
        @Value("\${metrics.password:}") password: String,
    ): SecurityFilterChain {
        http.securityMatcher("/actuator/prometheus")
            // No session and no cookie: Prometheus sends its credentials again on every scrape.
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            // CSRF protects cookie logins. This chain has no cookies, so there is nothing to forge.
            .csrf { it.disable() }

        if (user.isBlank() || password.isBlank()) {
            // Fail closed. Nobody can log in, because no user exists, and the rule says no anyway.
            http.authorizeHttpRequests { it.anyRequest().denyAll() }
                .httpBasic(Customizer.withDefaults())
        } else {
            // Only the hash is kept in memory, and Spring compares it in constant time.
            val metricsUser = User.withUsername(user).password(passwordEncoder.encode(password)).roles("METRICS").build()
            http.authorizeHttpRequests { it.anyRequest().hasRole("METRICS") }
                .userDetailsService(InMemoryUserDetailsManager(metricsUser))
                .httpBasic(Customizer.withDefaults())
        }
        return http.build()
    }
}
