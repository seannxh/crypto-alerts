package com.sean.cryptoalerts.auth

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.security.web.csrf.CsrfTokenRepository
import org.springframework.stereotype.Component

/** Starts a session for a user who has just proved their password. */
@Component
class LoginSessions(
    private val contexts: SecurityContextRepository,
    private val csrfTokens: CsrfTokenRepository,
) {

    fun start(user: User, request: HttpServletRequest, response: HttpServletResponse) {
        // Always use a fresh session id after logging in. If an attacker had planted an id
        // in the browser beforehand ("session fixation"), it stops working at this moment.
        if (request.getSession(false) != null) request.changeSessionId() else request.getSession(true)

        // The "principal" is the user id, so controllers can read it back as the Principal's name.
        val authentication = UsernamePasswordAuthenticationToken.authenticated(user.id, null, emptyList())
        val context = SecurityContextHolder.createEmptyContext().also { it.authentication = authentication }
        SecurityContextHolder.setContext(context)
        contexts.saveContext(context, request, response)

        // Hand out a fresh CSRF token too. The cookie is only a "double submit" secret that isn't
        // tied to the session, so a value planted in the browser before login (for example by a
        // sibling subdomain) must not survive into the logged-in session.
        csrfTokens.saveToken(csrfTokens.generateToken(request), request, response)
    }
}
