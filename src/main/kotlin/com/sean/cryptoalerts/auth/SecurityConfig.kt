package com.sean.cryptoalerts.auth

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.security.web.csrf.CookieCsrfTokenRepository
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.security.web.csrf.CsrfTokenRepository
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler
import org.springframework.web.filter.OncePerRequestFilter

@Configuration
@EnableWebSecurity
class SecurityConfig {

    /** Where the logged-in user is remembered: in the session, which Spring Session keeps in Redis. */
    @Bean
    fun securityContextRepository(): SecurityContextRepository = HttpSessionSecurityContextRepository()

    /**
     * Everything needs a logged-in user except fetching the CSRF cookie, registering, logging in
     * and the health check. The browser proves who it is with the session cookie, and Spring
     * looks the session up before any controller runs.
     *
     * "/error" must stay open. Spring renders every error response, such as a 400 or 409, by
     * forwarding to that path. If it needed a login, a caller who is not logged in would always
     * see 401 instead of the real error.
     */
    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        contexts: SecurityContextRepository,
        csrfTokens: CsrfTokenRepository,
    ): SecurityFilterChain = http
        .securityContext { it.securityContextRepository(contexts) }
        // Browsers send the session cookie by themselves, so another website could make a logged-in
        // user's browser send a request. CSRF protection stops that: every request that changes
        // something must also carry a secret copied from the XSRF-TOKEN cookie into the
        // X-XSRF-TOKEN header, which only our own pages can do.
        .csrf {
            it.csrfTokenRepository(csrfTokens).csrfTokenRequestHandler(CsrfTokenRequestAttributeHandler())
        }
        .addFilterAfter(CsrfCookieFilter(), BasicAuthenticationFilter::class.java)
        .authorizeHttpRequests {
            it.requestMatchers(
                "/api/auth/csrf", "/api/auth/register", "/api/auth/login",
                "/actuator/health", "/actuator/health/**", "/error",
            ).permitAll().anyRequest().authenticated()
        }
        // No login page to send people to. Just say 401.
        .exceptionHandling { it.authenticationEntryPoint(HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)) }
        // Logging out deletes the session, so the old cookie stops working at once.
        .logout {
            it.logoutUrl("/api/auth/logout").logoutSuccessHandler(HttpStatusReturningLogoutSuccessHandler())
        }
        .build()

    /**
     * Keeps the CSRF token in the XSRF-TOKEN cookie, which page scripts must be able to read.
     * It gets the same Secure setting as the session cookie, and SameSite=Lax. Spring would
     * only add Secure when it can see that the request itself was HTTPS, which behind a proxy
     * that ends the HTTPS connection it can't.
     */
    @Bean
    fun csrfTokenRepository(
        @Value("\${server.servlet.session.cookie.secure:true}") secure: Boolean,
    ): CsrfTokenRepository = CookieCsrfTokenRepository.withHttpOnlyFalse().apply {
        setCookieCustomizer { it.secure(secure).sameSite("Lax") }
    }

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()
}

/**
 * Spring creates the CSRF token only when something asks for it. This filter asks on every
 * request, which makes Spring send the XSRF-TOKEN cookie, so a browser always has one to copy.
 */
class CsrfCookieFilter : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        (request.getAttribute(CsrfToken::class.java.name) as? CsrfToken)?.token
        chain.doFilter(request, response)
    }
}
