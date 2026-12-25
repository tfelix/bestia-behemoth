package net.bestia.login.gamelogin

import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.databind.annotation.JsonNaming
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.servlet.http.HttpServletRequest
import net.bestia.login.jwt.JwtService
import net.bestia.login.metrics.LoginMetrics
import net.bestia.login.metrics.LoginMetrics.GrantFlow
import net.bestia.login.ratelimit.ClientNetwork
import net.bestia.login.ratelimit.RateLimiter
import net.bestia.login.zone.ZoneEndpoints
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Duration

/**
 * The calls the game itself makes. Everything between /start and /exchange happens in the system
 * browser; /refresh replaces all three on every start after the first.
 *
 * The client is untrusted throughout: it chooses the redirect target (validated to a loopback
 * literal), the PKCE challenge (which it must later prove it can open) and the state nonce (which
 * is only ever echoed back). Nothing it sends decides which account is authenticated.
 */
@RestController
@RequestMapping("/api/v1/auth/game")
class GameLoginController(
  private val loginSessionService: LoginSessionService,
  private val loginGrants: LoginGrants,
  private val refreshTokenService: RefreshTokenService,
  private val jwtService: JwtService,
  private val rateLimiter: RateLimiter,
  private val metrics: LoginMetrics,
  private val worldGate: WorldRebirthGate,
  private val zoneEndpoints: ZoneEndpoints,
  private val config: GameLoginConfig,
) {

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class StartRequest(
    val redirectUri: String,
    val codeChallenge: String,
    val codeChallengeMethod: String,
    val state: String,
    val intent: LoginIntent = LoginIntent.LOGIN
  )

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class StartResponse(
    val sessionId: String,
    val loginUrl: String,
    val expiresIn: Long
  )

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class ExchangeRequest(
    val code: String,
    val codeVerifier: String
  )

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class RefreshRequest(
    val refreshToken: String
  )

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class RevokeRequest(
    val refreshToken: String
  )

  /**
   * What both /exchange and /refresh return, so the client has one token-handling path regardless of
   * whether this start went through the browser.
   *
   * [refreshToken] is always a fresh one. The client must replace what it stored: the token it sent
   * is spent, and presenting it again is what the server reads as a stolen copy.
   *
   * The addresses are here so a player who enters another login server needs to enter nothing else.
   *
   * @property zoneEndpoint `host:port` of the zone node to connect to; null means the client's own default
   * @property apiUrl base URL of the api-server; null means the client's own default
   */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class ExchangeResponse(
    val token: String,
    val refreshToken: String,
    val zoneEndpoint: String? = null,
    val apiUrl: String? = null,
  )

  data class GameLoginFailure(
    val error: GameLoginError,
    val message: String?
  )

  @PostMapping("/start")
  fun start(
    @RequestBody request: StartRequest,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    if (!allow(servletRequest, "start")) {
      return tooManyRequests()
    }

    return try {
      // Before the browser opens: a sign-in finished there could not be used for a while.
      worldGate.requireWorld()
      val started = loginSessionService.start(
        redirectUri = request.redirectUri,
        codeChallenge = request.codeChallenge,
        challengeMethod = request.codeChallengeMethod,
        clientState = request.state,
        intent = request.intent
      )

      metrics.grantOk(LoginClient.GAME, GrantFlow.START)

      ResponseEntity.ok(
        StartResponse(
          sessionId = started.sessionId,
          loginUrl = started.loginUrl,
          expiresIn = started.expiresInSeconds
        )
      )
    } catch (e: GameLoginException) {
      LOG.debug(e) { "Rejected game login start" }
      failure(e, GrantFlow.START)
    }
  }

  @PostMapping("/exchange")
  fun exchange(
    @RequestBody request: ExchangeRequest,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    if (!allow(servletRequest, "exchange")) {
      return tooManyRequests()
    }

    return try {
      val account = loginGrants.redeemCode(request.code, request.codeVerifier, LoginClient.GAME)
      metrics.grantOk(LoginClient.GAME, GrantFlow.EXCHANGE)

      ResponseEntity.ok(
        ExchangeResponse(
          token = jwtService.createLoginToken(account.id, account.role),
          refreshToken = refreshTokenService.issueForNewSession(account.id, LoginClient.GAME),
          zoneEndpoint = zoneEndpoints.forAccount(account.id),
          apiUrl = config.apiBaseUrl,
        )
      )
    } catch (e: GameLoginException) {
      LOG.debug(e) { "Rejected game login exchange" }
      failure(e, GrantFlow.EXCHANGE)
    }
  }

  /**
   * The whole point of the exercise: a client that already has a refresh token starts the game
   * without a browser, a loopback listener or a passkey prompt. [LoginGrants.refresh] re-examines the
   * token and the account before a zone token is minted.
   */
  @PostMapping("/refresh")
  fun refresh(
    @RequestBody request: RefreshRequest,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    if (!allow(servletRequest, "refresh")) {
      return tooManyRequests()
    }

    return try {
      // Before the token is spent, so the client keeps the one it has and tries again later.
      worldGate.requireWorld()
      val (account, refreshToken) = loginGrants.refresh(request.refreshToken, LoginClient.GAME)
      metrics.grantOk(LoginClient.GAME, GrantFlow.REFRESH)

      ResponseEntity.ok(
        ExchangeResponse(
          token = jwtService.createLoginToken(account.id, account.role),
          refreshToken = refreshToken,
          zoneEndpoint = zoneEndpoints.forAccount(account.id),
          apiUrl = config.apiBaseUrl,
        )
      )
    } catch (e: GameLoginException) {
      LOG.debug(e) { "Rejected refresh" }
      failure(e, GrantFlow.REFRESH)
    }
  }

  /**
   * Whether a stored refresh token would still be taken, without spending it, so the main menu can offer to
   * play instead of to sign in. 204 if a refresh would succeed, 400 if it would be refused.
   *
   * Tells the caller nothing a refresh would not, and is rate limited like one. The world gate is left out on
   * purpose: a rebirth keeps the token good, and the refresh that follows reports it.
   */
  @PostMapping("/check")
  fun check(
    @RequestBody request: RefreshRequest,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    if (!allow(servletRequest, "check")) {
      return tooManyRequests()
    }

    if (loginGrants.canRefresh(request.refreshToken, LoginClient.GAME)) {
      return ResponseEntity.noContent().build<Void>()
    }

    return ResponseEntity.badRequest().body(GameLoginFailure(GameLoginError.INVALID_GRANT, null))
  }

  /**
   * Signs one client out: the chain the presented token belongs to stops working, on the server and
   * not only on the machine that asked.
   *
   * Answers the same way whether the token was live, already dead or never existed. There is nothing
   * a caller could do with the difference except find out whether a token it guessed is real.
   */
  @PostMapping("/revoke")
  fun revoke(
    @RequestBody request: RevokeRequest,
    servletRequest: HttpServletRequest
  ): ResponseEntity<Void> {
    if (!allow(servletRequest, "revoke")) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).build()
    }

    refreshTokenService.revokeFamilyOf(request.refreshToken)

    return ResponseEntity.noContent().build()
  }

  /**
   * Keyed on the client's address. Behind the TLS proxy that is the forwarded one, which Tomcat takes from
   * X-Forwarded-For only when the proxy sent it (`server.forward-headers-strategy`), so a caller cannot pick
   * its own bucket.
   */
  private fun allow(request: HttpServletRequest, bucket: String): Boolean {
    return rateLimiter.tryAcquire("$bucket:${ClientNetwork.of(request)}", REQUESTS_PER_WINDOW, WINDOW)
  }

  private fun tooManyRequests(): ResponseEntity<GameLoginFailure> {
    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
      .body(GameLoginFailure(GameLoginError.INVALID_REQUEST, "Too many requests"))
  }

  private fun failure(e: GameLoginException, flow: GrantFlow): ResponseEntity<GameLoginFailure> {
    metrics.grantRefused(LoginClient.GAME, flow, e.reason)

    val status = when (e.error) {
      GameLoginError.INVALID_REQUEST -> HttpStatus.BAD_REQUEST
      GameLoginError.INVALID_GRANT -> HttpStatus.BAD_REQUEST
      GameLoginError.ACCOUNT_UNAVAILABLE -> HttpStatus.FORBIDDEN
      // Not a 4xx: the client throws a refused refresh token away, and this one is still good.
      GameLoginError.WORLD_REBIRTH -> HttpStatus.SERVICE_UNAVAILABLE
    }

    // The enum is all the client is told. The reason lives in the log, because distinguishing an
    // expired code from a spent one from a wrong verifier only helps whoever is guessing.
    return ResponseEntity.status(status).body(GameLoginFailure(e.error, null))
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private const val REQUESTS_PER_WINDOW = 20
    private val WINDOW: Duration = Duration.ofMinutes(1)
  }
}
