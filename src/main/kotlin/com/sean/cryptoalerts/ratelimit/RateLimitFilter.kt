package com.sean.cryptoalerts.ratelimit

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Gives each caller a token bucket and answers 429 when it is empty. Two scopes:
 *
 * - "auth": everything under /api/auth (login, register, csrf). Nobody is logged in yet, so the caller is the client
 *   IP address. This is what makes password guessing slow.
 * - "user": everything under /api/alerts, and /api/prices. The caller is the logged-in user, whatever device or IP.
 *
 * Where it runs: RateLimitConfig registers this filter AFTER Spring Security's filter chain. By then
 * Security has already looked up the session, so we can read who is logged in. The password check is
 * not in a filter but in AuthController, which comes later still, so the "auth" limit still stops a
 * guess before the password is checked. (A request Security refuses itself, such as 401 or a CSRF 403,
 * never reaches this filter. Those cost an attacker nothing worth limiting.)
 *
 * The IP is request.remoteAddr and nothing else, and this filter never reads X-Forwarded-For itself,
 * because anyone can send a fake one and get a fresh bucket for every request. Behind a reverse
 * proxy, remoteAddr would be the proxy's address and all users would share ONE auth bucket. So the
 * production setup sets FORWARD_HEADERS=native. Then Tomcat itself replaces remoteAddr with the
 * X-Forwarded-For address, but only when the connection comes from a private-network address (the
 * proxy), never from the internet. This works only because the app's port is not published, so the
 * proxy is the only thing that can reach it. Don't publish the app's port in production.
 *
 * Limits are per IP: people on the same network (an office, a school) share one "auth" bucket.
 */
class RateLimitFilter(
    private val limiter: RateLimiter,
    private val authSettings: BucketSettings,
    private val userSettings: BucketSettings,
) : OncePerRequestFilter() {

    /** Which bucket a request belongs to. */
    private class Caller(val scope: String, val id: String, val settings: BucketSettings)

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        // No caller to limit (health check, an unknown path, or a not-logged-in user, who gets 401 anyway).
        val caller = callerOf(request)
        if (caller == null) {
            chain.doFilter(request, response)
            return
        }

        val decision = limiter.tryTake(caller.scope, caller.id, caller.settings)
        response.setHeader("X-RateLimit-Limit", caller.settings.capacity.toString())
        decision.remaining?.let { response.setHeader("X-RateLimit-Remaining", it.toString()) }

        if (decision.allowed) {
            chain.doFilter(request, response)
            return
        }

        // Write the answer ourselves instead of calling sendError, which would forward to "/error".
        response.status = HttpStatus.TOO_MANY_REQUESTS.value()
        response.setHeader("Retry-After", decision.retryAfterSeconds.toString())
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.writer.write(
            """{"error":"too_many_requests","message":"Too many requests. Try again in ${decision.retryAfterSeconds} seconds."}""",
        )
    }

    private fun callerOf(request: HttpServletRequest): Caller? {
        val path = request.requestURI.removePrefix(request.contextPath)
        return when {
            path.startsWith("/api/auth/") -> Caller("auth", request.remoteAddr, authSettings)
            path == "/api/prices" || path == "/api/alerts" || path.startsWith("/api/alerts/") ->
                loggedInUserId()?.let { Caller("user", it, userSettings) }
            else -> null
        }
    }

    private fun loggedInUserId(): String? {
        val authentication = SecurityContextHolder.getContext().authentication ?: return null
        if (authentication is AnonymousAuthenticationToken || !authentication.isAuthenticated) return null
        return authentication.name
    }
}
