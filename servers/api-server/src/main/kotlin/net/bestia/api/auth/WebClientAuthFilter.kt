package net.bestia.api.auth

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import net.bestia.api.metrics.ApiRoute
import net.bestia.api.metrics.AuthMetrics
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.server.ResponseStatusException

/**
 * Every call under `/v1/web-client/` names the one account it acts for, in one of two ways:
 *
 * - `Bearer <web client token>`, the web client's, good for everything;
 * - `Ticket <ticket>`, the game client's HTTP ticket from its socket handshake, good for the map, the guild
 *   emblems, the texts and bug reports only.
 *
 * The OpenAPI document and the push key are public, and the socket authenticates in its first frame, because a
 * browser cannot put a header on a WebSocket handshake. Paths are judged as the servlet decoded and normalised
 * them, which is also the form the routes are matched against.
 */
@Component
class WebClientAuthFilter(
  private val verifier: WebClientTokenVerifier,
  private val tickets: TicketOwners,
  private val rateLimiter: AccountRateLimiter,
  private val metrics: AuthMetrics,
) : OncePerRequestFilter() {

  override fun shouldNotFilter(request: HttpServletRequest): Boolean {
    val path = pathOf(request)
    return !path.startsWith(PREFIX) || path in PUBLIC_PATHS
  }

  override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
    val path = pathOf(request)
    val map = MAP_ROUTE.matches(path)
    val ticketRoute = map || EMBLEM_ROUTE.matches(path) || TEXT_ROUTE.matches(path) || path == BUG_REPORT_PATH
    val authorization = request.getHeader(HttpHeaders.AUTHORIZATION)
    val scheme = AuthMetrics.Scheme.of(authorization)
    val accountId = try {
      accountOf(authorization, ticketRoute)
    } catch (e: ResponseStatusException) {
      metrics.rejected(scheme, AuthMetrics.Rejection.ZONE_ERROR, ApiRoute.of(path))
      response.status = e.statusCode.value()
      return
    }

    if (accountId == null) {
      metrics.rejected(scheme, AuthMetrics.Rejection.UNAUTHORIZED, ApiRoute.of(path))
      response.status = HttpStatus.UNAUTHORIZED.value()
      return
    }

    if (!rateLimiter.tryAcquire(accountId, map)) {
      metrics.rejected(scheme, AuthMetrics.Rejection.RATE_LIMITED, ApiRoute.of(path))
      response.status = HttpStatus.TOO_MANY_REQUESTS.value()
      response.setHeader(HttpHeaders.RETRY_AFTER, "60")
      return
    }

    request.setAttribute(ACCOUNT_ID, accountId)
    chain.doFilter(request, response)
  }

  private fun accountOf(authorization: String?, ticketRoute: Boolean): Long? {
    val (scheme, credential) = authorization?.split(' ', limit = 2)?.takeIf { it.size == 2 } ?: return null
    if (credential.isBlank()) {
      return null
    }

    return when {
      scheme.equals(BEARER, ignoreCase = true) -> verifier.verify(credential)?.accountId
      scheme.equals(TICKET, ignoreCase = true) && ticketRoute -> tickets.accountFor(credential)
      else -> null
    }
  }

  private fun pathOf(request: HttpServletRequest): String {
    return request.servletPath + (request.pathInfo ?: "")
  }

  companion object {
    const val ACCOUNT_ID = "net.bestia.api.accountId"

    private const val PREFIX = "/v1/web-client/"
    private const val BEARER = "Bearer"
    private const val TICKET = "Ticket"
    private val PUBLIC_PATHS = setOf("/v1/web-client/ws", "/v1/web-client/openapi.json", "/v1/web-client/push/key")

    /** The map routes of `MapController`; with [EMBLEM_ROUTE], [TEXT_ROUTE] and [BUG_REPORT_PATH], the only routes a game client's ticket opens. */
    internal val MAP_ROUTE = Regex("""^/v1/web-client/masters/\d+/map/(meta|find|regions|layers/\d+|places/-?\d+|t/\d+/-?\d+/-?\d+\.png|h/\d+/\d+/-?\d+/-?\d+\.png)$""")

    private val EMBLEM_ROUTE = Regex("""^/v1/web-client/emblems/[0-9a-f]{64}\.png$""")

    private val TEXT_ROUTE = Regex("""^/v1/web-client/texts/[0-9a-f]{32}/[a-z]{2}$""")

    private const val BUG_REPORT_PATH = "/v1/web-client/bug-reports"
  }
}
