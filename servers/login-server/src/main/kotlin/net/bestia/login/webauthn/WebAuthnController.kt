package net.bestia.login.webauthn

import org.springframework.web.bind.annotation.CookieValue
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.databind.annotation.JsonNaming
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.servlet.http.HttpServletRequest
import net.bestia.login.account.AccountLoginGuard
import net.bestia.login.account.AccountRepository
import net.bestia.login.account.loginmethod.CredentialRole
import net.bestia.login.account.loginmethod.WebAuthnCredentialRepository
import net.bestia.login.account.security.AccountSecurityLog
import net.bestia.login.account.security.SecurityEventType
import net.bestia.login.gamelogin.BrowserLoginService
import net.bestia.login.gamelogin.GameLoginException
import net.bestia.login.gamelogin.LoginIntent
import net.bestia.login.gamelogin.LoginSession
import net.bestia.login.recovery.PendingRecoveryService
import net.bestia.login.metrics.LoginMetrics
import net.bestia.login.metrics.LoginMetrics.CeremonyResult
import net.bestia.login.metrics.LoginMetrics.CeremonyStep
import net.bestia.login.pow.ProofOfWorkResult
import net.bestia.login.pow.ProofOfWorkService
import net.bestia.login.recovery.AccountRecoveryService
import net.bestia.login.ratelimit.ClientNetwork
import net.bestia.login.ratelimit.RateLimiter
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The browser half of the flow. Called by the login page's JavaScript, never by the game.
 *
 * Every call carries the login session id and the binding cookie the login page set. The id alone is not
 * enough: whoever started the login knows it too. The cookie is SameSite=Strict, so a cross-site request
 * cannot ride on it.
 */
@RestController
@RequestMapping("/api/v1/webauthn")
class WebAuthnController(
  private val registrationService: WebAuthnRegistrationService,
  private val assertionService: WebAuthnAssertionService,
  private val browserLogin: BrowserLoginService,
  private val recoveryService: AccountRecoveryService,
  private val accounts: AccountRepository,
  private val credentials: WebAuthnCredentialRepository,
  private val pendingRecoveries: PendingRecoveryService,
  private val securityLog: AccountSecurityLog,
  private val accountLoginGuard: AccountLoginGuard,
  private val rateLimiter: RateLimiter,
  private val proofOfWork: ProofOfWorkService,
  private val objectMapper: ObjectMapper,
  private val webAuthnConfig: WebAuthnConfig,
  private val metrics: LoginMetrics
) {

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class AssertOptionsRequest(
    val sessionId: String,
    val altcha: String? = null
  )

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class RegisterOptionsRequest(
    val sessionId: String,
    val displayName: String,
    /** The version of the terms the player was shown and ticked. */
    val acceptedTermsVersion: String? = null,
    val altcha: String? = null
  )

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class AddCredentialRequest(
    val sessionId: String
  )

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class RecoverOptionsRequest(
    val sessionId: String,
    val displayName: String,
    val recoveryCode: String,
    val altcha: String? = null
  )

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class OptionsResponse(
    val ceremonyId: String,
    /** The inner options object, ready for `PublicKeyCredential.parse*OptionsFromJSON`. */
    val publicKey: JsonNode
  )

  /**
   * The credential is forwarded as the JSON the browser produced. The library parses that exact
   * wire format itself, and re-modelling it here would only create a second representation to
   * drift from the first.
   */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class VerifyRequest(
    val ceremonyId: String,
    val credential: JsonNode
  )

  /**
   * Carries no redirect. The authorization code is minted separately, once the player says they
   * are ready to return, because it lives only a minute and this page may still have recovery
   * codes to be written down or a second passkey to enrol.
   */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class VerifyResponse(
    /** False after a recovery that waits: its passkey signs nobody in yet. */
    val authenticated: Boolean,
    val recoveryCode: String? = null,
    /** When the account's waiting recovery completes. Told to whoever recovers, and to an owner signing in. */
    val recoveryPendingUntil: Instant? = null
  )

  data class WebAuthnFailure(
    val error: String
  )

  @PostMapping("/assert/options")
  fun assertOptions(
    @RequestBody request: AssertOptionsRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    if (!allow(servletRequest, "assert-options")) {
      return tooManyRequests()
    }
    if (!solved(request.altcha)) {
      return unsolved()
    }

    return handle(CeremonyStep.ASSERT_OPTIONS) {
      val session = browserLogin.requireUsable(request.sessionId, browserBinding)
      val started = assertionService.start(session.idHash)

      OptionsResponse(
        ceremonyId = started.ceremonyId,
        publicKey = publicKeyOf(started.request.toCredentialsGetJson())
      )
    }
  }

  @PostMapping("/assert/verify")
  fun assertVerify(
    @RequestBody request: VerifyRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    if (!allow(servletRequest, "assert-verify")) {
      return tooManyRequests()
    }

    return handle(CeremonyStep.ASSERT_VERIFY) {
      val finished = assertionService.finish(
        request.ceremonyId,
        objectMapper.writeValueAsString(request.credential)
      )

      val session = bindLoginSession(finished.loginSessionIdHash, finished.accountId, finished.credentialRowId, browserBinding)
      securityLog.record(finished.accountId, SecurityEventType.SIGNED_IN, finished.credentialRowId, session?.client)

      // A recovery started by someone else shows here, where the owner can still cancel it.
      val pendingRecovery = pendingRecoveries.pendingFor(finished.accountId)
        ?.takeIf { finished.role == CredentialRole.OWNER }

      VerifyResponse(authenticated = true, recoveryPendingUntil = pendingRecovery?.completesAt?.let(::instantOf))
    }
  }

  @PostMapping("/register/options")
  fun registerOptions(
    @RequestBody request: RegisterOptionsRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    if (!allow(servletRequest, "register-options")) {
      return tooManyRequests()
    }
    if (!solved(request.altcha)) {
      return unsolved()
    }
    if (!allow(servletRequest, "sign-ups-of-the-day", webAuthnConfig.signUpsPerAddressAndDay, DAY)) {
      return tooManyRequests()
    }

    return handle(CeremonyStep.REGISTER_OPTIONS) {
      val session = browserLogin.requireUsable(request.sessionId, browserBinding)
      val started = registrationService.startAccountRegistration(
        displayName = request.displayName,
        acceptedTermsVersion = request.acceptedTermsVersion,
        loginSessionIdHash = session.idHash
      )

      OptionsResponse(
        ceremonyId = started.ceremonyId,
        publicKey = publicKeyOf(started.request.toCredentialsCreateJson())
      )
    }
  }

  @PostMapping("/register/verify")
  fun registerVerify(
    @RequestBody request: VerifyRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    if (!allow(servletRequest, "register-verify")) {
      return tooManyRequests()
    }

    return handle(CeremonyStep.REGISTER_VERIFY) {
      val finished = registrationService.finishRegistration(
        request.ceremonyId,
        objectMapper.writeValueAsString(request.credential),
        accepted = setOf(CeremonyType.REGISTRATION, CeremonyType.RECOVERY)
      )

      val usableFrom = finished.usableFrom
      if (usableFrom == null) {
        bindLoginSession(finished.loginSessionIdHash, finished.accountId, finished.credentialRowId, browserBinding)
      }

      VerifyResponse(
        authenticated = usableFrom == null,
        recoveryCode = finished.recoveryCode,
        recoveryPendingUntil = usableFrom?.let(::instantOf)
      )
    }
  }

  /**
   * Enrols an extra passkey or security key on the account that has just authenticated, before the
   * player returns to the game.
   *
   * Authorized by the login session in the AUTHENTICATED state, which only a completed ceremony can
   * produce, presented by the browser it is bound to.
   */
  @PostMapping("/credentials/options")
  fun addCredentialOptions(
    @RequestBody request: AddCredentialRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    if (!allow(servletRequest, "credential-options")) {
      return tooManyRequests()
    }

    return handle(CeremonyStep.CREDENTIAL_OPTIONS) {
      val session = browserLogin.requireAuthenticated(request.sessionId, browserBinding)
      requireEnrolmentWindow(session)
      requireOwnerPasskey(session)

      val started = registrationService.startCredentialRegistration(
        accountId = requireAccount(session.accountId),
        loginSessionIdHash = session.idHash
      )

      OptionsResponse(
        ceremonyId = started.ceremonyId,
        publicKey = publicKeyOf(started.request.toCredentialsCreateJson())
      )
    }
  }

  @PostMapping("/credentials/verify")
  fun addCredentialVerify(
    @RequestBody request: VerifyRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    if (!allow(servletRequest, "credential-verify")) {
      return tooManyRequests()
    }

    return handle(CeremonyStep.CREDENTIAL_VERIFY) {
      registrationService.finishRegistration(
        request.ceremonyId,
        objectMapper.writeValueAsString(request.credential),
        accepted = setOf(CeremonyType.ADD_CREDENTIAL)
      ) { ceremony -> authorizeEnrolment(ceremony, browserBinding) }

      VerifyResponse(authenticated = true)
    }
  }

  /**
   * Redeems a recovery code and returns the options for the replacement passkey.
   *
   * The code by itself signs nobody in. The account only becomes reachable again once the new
   * credential has been created and verified, so a leaked code is worth nothing without also
   * completing a ceremony on a real authenticator.
   */
  @PostMapping("/recover/options")
  fun recoverOptions(
    @RequestBody request: RecoverOptionsRequest,
    @CookieValue(name = BrowserLoginService.BINDING_COOKIE, required = false) browserBinding: String?,
    servletRequest: HttpServletRequest
  ): ResponseEntity<*> {
    if (!allow(servletRequest, "recover", RECOVERY_ATTEMPTS_PER_WINDOW, RECOVERY_WINDOW)) {
      return tooManyRequests()
    }
    if (!solved(request.altcha)) {
      return unsolved()
    }

    return handle(CeremonyStep.RECOVER_OPTIONS) {
      val session = browserLogin.requireUsable(request.sessionId, browserBinding)

      val started = recoveryService.startRecovery(
        displayName = request.displayName,
        recoveryCode = request.recoveryCode,
        loginSessionIdHash = session.idHash
      )

      OptionsResponse(
        ceremonyId = started.ceremonyId,
        publicKey = publicKeyOf(started.request.toCredentialsCreateJson())
      )
    }
  }

  /** An account-management ceremony has no login session waiting on it. */
  private fun bindLoginSession(
    loginSessionIdHash: String?,
    accountId: Long,
    credentialId: Long,
    browserBinding: String?
  ): LoginSession? {
    return loginSessionIdHash?.let { browserLogin.authenticate(it, accountId, credentialId, browserBinding) }
  }

  /** Everything the options call checked, again: the session may have moved on or the account been banned since. */
  private fun authorizeEnrolment(ceremony: WebAuthnCeremony, browserBinding: String?) {
    val sessionIdHash = ceremony.loginSessionIdHash
      ?: throw WebAuthnException("Credential ceremony has no login session")

    val session = browserLogin.requireAuthenticatedByHash(sessionIdHash, browserBinding)
    requireEnrolmentWindow(session)
    requireOwnerPasskey(session)

    if (session.accountId != ceremony.accountId) {
      throw WebAuthnException("Credential ceremony and login session name different accounts")
    }

    val account = accounts.findById(requireAccount(ceremony.accountId)).orElseThrow {
      WebAuthnException("Account no longer exists")
    }

    accountLoginGuard.denialReason(account)?.let { reason ->
      LOG.info { "Refusing to add a passkey: $reason" }
      throw WebAuthnException("Account may not log in")
    }
  }

  private fun requireOwnerPasskey(session: LoginSession) {
    val credential = session.credentialId?.let { credentials.findById(it).orElse(null) }

    if (credential?.role != CredentialRole.OWNER) {
      throw WebAuthnException("Only an owner passkey may add a passkey")
    }
  }

  /**
   * Only shortly after the sign-in: a credential survives every later revocation, so it needs a fresh proof. The
   * security page is opened for this, so its whole session counts as fresh.
   */
  private fun requireEnrolmentWindow(session: LoginSession) {
    if (session.intent == LoginIntent.MANAGE) {
      return
    }

    val authenticatedAt = session.authenticatedAt
    val fresh = authenticatedAt != null &&
      authenticatedAt.plusSeconds(webAuthnConfig.credentialEnrolmentSeconds).isAfter(LocalDateTime.now())

    if (!fresh) {
      throw WebAuthnException("Login session may not enrol a passkey now")
    }
  }

  private fun instantOf(time: LocalDateTime): Instant {
    return time.atZone(ZoneId.systemDefault()).toInstant()
  }

  private fun requireAccount(accountId: Long?): Long {
    return accountId ?: throw WebAuthnException("Authenticated session carries no account")
  }

  /**
   * `toCredentialsGetJson` / `toCredentialsCreateJson` emit the whole `navigator.credentials`
   * argument. The page only wants what goes under `publicKey`, which is what the browser's
   * `parse*OptionsFromJSON` helpers consume.
   */
  private fun publicKeyOf(credentialsJson: String): JsonNode {
    return objectMapper.readTree(credentialsJson).get("publicKey")
      ?: throw WebAuthnException("Ceremony options carried no publicKey member")
  }

  private fun allow(
    request: HttpServletRequest,
    bucket: String,
    limit: Int = REQUESTS_PER_WINDOW,
    window: Duration = WINDOW
  ): Boolean {
    return rateLimiter.tryAcquire("$bucket:${ClientNetwork.of(request)}", limit, window)
  }

  /**
   * Only the calls that start a ceremony need a solution. They are the ones open to anyone and the ones that write
   * a row; every later call needs the ceremony id they hand out.
   */
  private fun solved(altcha: String?): Boolean {
    return proofOfWork.verify(altcha) == ProofOfWorkResult.OK
  }

  /** Tells the page apart from other failures, so it can solve a fresh challenge and try once more. */
  private fun unsolved(): ResponseEntity<WebAuthnFailure> {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(WebAuthnFailure(PROOF_OF_WORK_ERROR))
  }

  private fun tooManyRequests(): ResponseEntity<WebAuthnFailure> {
    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(WebAuthnFailure("Too many requests"))
  }

  /**
   * One failure string for every way a ceremony can fail. Telling the page whether the credential
   * was unknown, the challenge stale, or the signature wrong hands a probe to whoever is guessing.
   */
  private fun <T : Any> handle(step: CeremonyStep, block: () -> T): ResponseEntity<*> {
    return try {
      ResponseEntity.ok(block()).also { metrics.ceremony(step, CeremonyResult.OK) }
    } catch (e: RecoveryPendingException) {
      LOG.info { "WebAuthn ceremony rejected: ${e.message}" }
      metrics.ceremony(step, CeremonyResult.REJECTED)
      ResponseEntity.status(HttpStatus.BAD_REQUEST).body(WebAuthnFailure(RECOVERY_PENDING_ERROR))
    } catch (e: TermsNotAcceptedException) {
      LOG.info { "WebAuthn ceremony rejected: ${e.message}" }
      metrics.ceremony(step, CeremonyResult.REJECTED)
      ResponseEntity.status(HttpStatus.BAD_REQUEST).body(WebAuthnFailure(TERMS_NOT_ACCEPTED_ERROR))
    } catch (e: UnknownCredentialException) {
      LOG.warn(e) { "WebAuthn ceremony rejected" }
      metrics.ceremony(step, CeremonyResult.UNKNOWN_CREDENTIAL)
      ResponseEntity.status(HttpStatus.BAD_REQUEST).body(WebAuthnFailure(UNKNOWN_CREDENTIAL_ERROR))
    } catch (e: WebAuthnException) {
      LOG.warn(e) { "WebAuthn ceremony rejected" }
      metrics.ceremony(step, CeremonyResult.REJECTED)
      badRequest()
    } catch (e: GameLoginException) {
      LOG.warn(e) { "WebAuthn ceremony rejected" }
      metrics.ceremony(step, CeremonyResult.SESSION_REFUSED)
      metrics.sessionRefused(e.reason)
      badRequest()
    }
  }

  private fun badRequest(): ResponseEntity<WebAuthnFailure> {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(WebAuthnFailure(GENERIC_ERROR))
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private const val GENERIC_ERROR = "Authentication failed"

    // Stable across releases: the client string-matches on it to show a specific message. The rest
    // of the failure space stays folded into GENERIC_ERROR - see UnknownCredentialException.
    private const val UNKNOWN_CREDENTIAL_ERROR = "unknown_credential"
    private const val RECOVERY_PENDING_ERROR = "recovery_pending"
    private const val PROOF_OF_WORK_ERROR = "proof_of_work"
    private const val TERMS_NOT_ACCEPTED_ERROR = "terms_not_accepted"
    private const val REQUESTS_PER_WINDOW = 30
    private val WINDOW: Duration = Duration.ofMinutes(1)
    private val DAY: Duration = Duration.ofDays(1)

    // Recovery is the weakest link in an account model that holds no email address, so it gets its
    // own, far tighter budget.
    private const val RECOVERY_ATTEMPTS_PER_WINDOW = 5
    private val RECOVERY_WINDOW: Duration = Duration.ofMinutes(15)
  }
}
