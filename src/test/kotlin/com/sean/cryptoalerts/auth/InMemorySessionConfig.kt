package com.sean.cryptoalerts.auth

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.session.MapSessionRepository
import org.springframework.session.SessionRepository
import org.springframework.session.config.annotation.web.http.EnableSpringHttpSession
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps sessions in memory instead of Redis. It is only switched on with auth.session-store=memory,
 * which the tests use so they don't need a running Redis. Never use it with more than one copy of the app.
 */
@Configuration
@ConditionalOnProperty(name = ["auth.session-store"], havingValue = "memory")
@EnableSpringHttpSession
class InMemorySessionConfig {

    @Bean
    fun sessionRepository(): SessionRepository<*> = MapSessionRepository(ConcurrentHashMap())
}
