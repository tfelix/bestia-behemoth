package net.bestia.login.account.security

import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.databind.annotation.JsonNaming
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.servlet.http.HttpServletRequest
import net.bestia.login.gamelogin.BrowserLoginService
import net.bestia.login.gamelogin.GameLoginException
import net.bestia.login.ratelimit.ClientNetwork
import net.bestia.login.ratelimit.RateLimiter
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.CookieValue
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Duration

/**
 * The account security page's calls, made by the login page's script once a passkey has signed it in. Like
 * every browser call of the login page, each one carries the login session id and its binding cookie.
 */
@RestController
@RequestMapping("/api/v1/account/security")
class AccountSecurityController(
  private val security: AccountSecurityService,
  private val rateLimiter: RateLimiter
) {

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class SessionRequest(val sessionId: String)

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class RenameRequest(val sessionId: String, val passkeyId: Long, val label: String?)

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class RemoveRequest(val sessionId: String, val passkeyId: Long)

  data class Failure(val error: String)

  @PostMapping("/overview")
  fun overview(
    @RequestBody request: SessionRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    return guarded(servletRequest) { security.overview(request.sessionId, browserBinding) }
  }

  @PostMapping("/passkeys/rename")
  fun rename(
    @RequestBody request: RenameRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    return guarded(servletRequest) {
      security.rename(request.sessionId, browserBinding, request.passkeyId, request.label)
      security.overview(request.sessionId, browserBinding)
    }
  }

  @PostMapping("/passkeys/remove")
  fun remove(
    @RequestBody request: RemoveRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    return guarded(servletRequest) {
      security.remove(request.sessionId, browserBinding, request.passkeyId)
      security.overview(request.sessionId, browserBinding)
    }
  }

  @PostMapping("/recovery-code")
  fun reissueRecoveryCode(
    @RequestBody request: SessionRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    return guarded(servletRequest) {
      security.reissueRecoveryCode(request.sessionId, browserBinding)
    }
  }

  @PostMapping("/recovery/cancel")
  fun cancelRecovery(
    @RequestBody request: SessionRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    return guarded(servletRequest) {
      security.cancelRecovery(request.sessionId, browserBinding)
    }
  }

  /** One failure string for every refusal, as at the ceremony endpoints; the reason is in the log. */
  private fun <T : Any> guarded(servletRequest: HttpServletRequest, block: () -> T): ResponseEntity<*> {
    if (!rateLimiter.tryAcquire("account-security:${ClientNetwork.of(servletRequest)}", REQUESTS_PER_WINDOW, WINDOW)) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Failure("Too many requests"))
    }

    return try {
      ResponseEntity.ok(block())
    } catch (e: AccountSecurityException) {
      LOG.info { "Security page request refused: ${e.message}" }
      refused()
    } catch (e: GameLoginException) {
      LOG.info { "Security page request refused: ${e.message}" }
      refused()
    }
  }

  private fun refused(): ResponseEntity<Failure> {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Failure("Request refused"))
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private const val REQUESTS_PER_WINDOW = 30
    private val WINDOW: Duration = Duration.ofMinutes(1)
  }
}
