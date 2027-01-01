package net.bestia.login.gamelogin

import net.bestia.login.account.Account
import net.bestia.login.account.AccountRepository
import net.bestia.login.account.AccountStatus
import net.bestia.login.ratelimit.RateLimiter
import net.bestia.login.scenario.BaseLoginScenario
import net.bestia.login.util.SecureTokens
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.aop.framework.ProxyFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionManager
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource
import org.springframework.transaction.interceptor.TransactionInterceptor
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * The row-level rules the end-to-end scenario cannot reach.
 *
 * Driven in process rather than over HTTP for two reasons: a token has to be planted with an expiry
 * in the past, and a ban has to be visible to the code that reads it - both of which need the test
 * and the server to share one transaction, which [net.bestia.login.scenario.SessionResumeScenario]
 * by definition does not. Extends the scenario base purely to share its Spring context, so this does
 * not stand up a second database container.
 */
class RefreshTokenServiceTest : BaseLoginScenario() {

  @Autowired
  private lateinit var refreshTokenService: RefreshTokenService

  @Autowired
  private lateinit var tokens: RefreshTokenRepository

  @Autowired
  private lateinit var accounts: AccountRepository

  @Autowired
  private lateinit var gameLoginController: GameLoginController

  @Autowired
  private lateinit var rateLimiter: RateLimiter

  @Autowired
  private lateinit var config: GameLoginConfig

  @Autowired
  private lateinit var transactions: PlatformTransactionManager

  /** As in a deployment, where a client may ask again. The shared context has that turned off. */
  private val retrying by lazy { RefreshTokenService(tokens, config.copy(refreshRetrySeconds = 30)) }

  @BeforeEach
  fun resetLimits() {
    rateLimiter.reset()
  }

  @Test
  fun `rotation issues a successor and retires its predecessor`() {
    val accountId = newAccount().id
    val first = refreshTokenService.issueForNewSession(accountId)

    val rotated = assertRotated(first)

    assertEquals(accountId, rotated.accountId)
    assertNotEquals(first, rotated.token)
    assertInstanceOf(
      RefreshTokenService.Rotation.Refused::class.java, refreshTokenService.rotate(first),
      "the predecessor must be spent"
    )
  }

  @Test
  fun `a successor stays in the family of the token it replaced`() {
    val accountId = newAccount().id
    val first = refreshTokenService.issueForNewSession(accountId)
    val second = assertRotated(first).token

    assertEquals(
      familyOf(first), familyOf(second),
      "a successor in a new family would make the chain unrevocable as a unit"
    )
  }

  @Test
  fun `only the newest token in a chain counts as usable`() {
    val accountId = newAccount().id

    refreshTokenService.issueForNewSession(accountId).let { assertRotated(it) }

    assertEquals(1, refreshTokenService.usableCountFor(accountId))
  }

  @Test
  fun `a token presented after it was spent takes its family down`() {
    val accountId = newAccount().id
    val first = refreshTokenService.issueForNewSession(accountId)
    val second = assertRotated(first).token

    refreshTokenService.rotate(first)

    assertInstanceOf(RefreshTokenService.Rotation.Refused::class.java, refreshTokenService.rotate(second))
    assertEquals(0, refreshTokenService.usableCountFor(accountId), "the whole chain must be gone")
  }

  /** Revocation must not reach past the family, or one stolen token would sign the player out everywhere. */
  @Test
  fun `a replay in one family leaves another family of the same account alone`() {
    val accountId = newAccount().id
    val desktop = refreshTokenService.issueForNewSession(accountId)
    val laptop = refreshTokenService.issueForNewSession(accountId)

    val desktopSuccessor = assertRotated(desktop).token
    refreshTokenService.rotate(desktop)

    assertInstanceOf(RefreshTokenService.Rotation.Refused::class.java, refreshTokenService.rotate(desktopSuccessor))
    assertInstanceOf(RefreshTokenService.Rotation.Rotated::class.java, refreshTokenService.rotate(laptop))
  }

  @Test
  fun `an expired token is refused`() {
    val accountId = newAccount().id
    val stale = plantToken(accountId, expiresAt = LocalDateTime.now().minusMinutes(1))

    assertInstanceOf(RefreshTokenService.Rotation.Refused::class.java, refreshTokenService.rotate(stale))
  }

  @Test
  fun `revoking an account ends every one of its sessions`() {
    val accountId = newAccount().id
    val desktop = refreshTokenService.issueForNewSession(accountId)
    val laptop = refreshTokenService.issueForNewSession(accountId)

    assertEquals(2, refreshTokenService.revokeAllForAccount(accountId))

    assertInstanceOf(RefreshTokenService.Rotation.Refused::class.java, refreshTokenService.rotate(desktop))
    assertInstanceOf(RefreshTokenService.Rotation.Refused::class.java, refreshTokenService.rotate(laptop))
  }

  /**
   * Nothing about the passkey ceremony is repeated on a resume, so the ban that was applied since has
   * to be caught here or a banned player simply keeps playing until their token runs out.
   */
  @Test
  fun `a banned account cannot resume and loses its standing sessions`() {
    val account = newAccount()
    val stored = refreshTokenService.issueForNewSession(account.id)

    account.status = AccountStatus.PERMA_BANNED
    accounts.save(account)

    val response = gameLoginController.refresh(
      GameLoginController.RefreshRequest(refreshToken = stored),
      MockHttpServletRequest()
    )

    assertEquals(403, response.statusCode.value())
    assertEquals(
      0, refreshTokenService.usableCountFor(account.id),
      "the successor minted before the guard ran must not be left behind"
    )
  }

  @Test
  fun `a check answers like a refresh would and spends nothing`() {
    val account = newAccount()
    val stored = refreshTokenService.issueForNewSession(account.id)

    assertEquals(204, check(stored), "a live token")
    assertEquals(204, check(stored), "the first check must not have spent it")
    assertRotated(stored)
    assertEquals(400, check(stored), "a spent token")
    assertEquals(400, check(plantToken(account.id, expiresAt = LocalDateTime.now().minusDays(1))), "an expired token")
    assertEquals(400, check(SecureTokens.randomToken()), "an unknown token")

    val banned = newAccount()
    val bannedToken = refreshTokenService.issueForNewSession(banned.id)
    banned.status = AccountStatus.PERMA_BANNED
    accounts.save(banned)

    assertEquals(400, check(bannedToken), "a banned account")
    assertEquals(1, refreshTokenService.usableCountFor(banned.id), "a check revokes nothing, the refresh does")
  }

  @Test
  fun `a client that lost the answer gets the same successor again`() {
    val accountId = newAccount().id
    val first = retrying.issueForNewSession(accountId)

    val successor = assertRotated(first, retrying).token

    assertEquals(accountId, retrying.accountOfUsable(first))
    assertEquals(successor, assertRotated(first, retrying).token)
    assertEquals(1, retrying.usableCountFor(accountId), "there must never be two tokens to go on with")
    assertRotated(successor, retrying)
  }

  @Test
  fun `a spent token takes its family down as soon as the successor was used`() {
    val accountId = newAccount().id
    val first = retrying.issueForNewSession(accountId)
    val second = assertRotated(first, retrying).token
    val third = assertRotated(second, retrying).token

    assertInstanceOf(RefreshTokenService.Rotation.Refused::class.java, retrying.rotate(first))

    assertInstanceOf(RefreshTokenService.Rotation.Refused::class.java, retrying.rotate(third))
    assertEquals(0, retrying.usableCountFor(accountId))
  }

  @Test
  fun `a spent token takes its family down once the time to ask again is over`() {
    val accountId = newAccount().id
    val first = retrying.issueForNewSession(accountId)
    val second = assertRotated(first, retrying).token
    tokens.save(tokens.findById(hash(first)).orElseThrow().apply { consumedAt = LocalDateTime.now().minusSeconds(31) })

    assertNull(retrying.accountOfUsable(first))
    assertInstanceOf(RefreshTokenService.Rotation.Refused::class.java, retrying.rotate(first))

    assertInstanceOf(RefreshTokenService.Rotation.Refused::class.java, retrying.rotate(second))
  }

  @Test
  fun `a client that signed out gets no successor again`() {
    val first = retrying.issueForNewSession(newAccount().id)
    val second = assertRotated(first, retrying).token

    retrying.revokeFamilyOf(second)

    assertInstanceOf(RefreshTokenService.Rotation.Refused::class.java, retrying.rotate(first))
  }

  /** In transactions of their own, as two requests have them: the later one waits for the row and must then see it. */
  @Test
  fun `two refreshes of one token at once get the same successor`() {
    val concurrent = withOwnTransactions(retrying)
    val threads = Executors.newFixedThreadPool(8)
    try {
      repeat(10) { round ->
        val accountId = -1_000L - round
        val first = threads.submit<String> { concurrent.issueForNewSession(accountId) }.get()
        val start = CountDownLatch(1)
        val rotations = List(8) { threads.submit<RefreshTokenService.Rotation> { start.await(); concurrent.rotate(first) } }
        start.countDown()

        assertEquals(1, rotations.map { it.get() }.toSet().size)
        assertInstanceOf(RefreshTokenService.Rotation.Rotated::class.java, rotations.first().get())
        threads.submit { concurrent.revokeAllForAccount(accountId) }.get()
      }
    } finally {
      threads.shutdown()
    }
  }

  @Test
  fun `the sweeper only removes tokens that can no longer be presented`() {
    val accountId = newAccount().id
    val stale = plantToken(accountId, expiresAt = LocalDateTime.now().minusDays(1))
    val live = refreshTokenService.issueForNewSession(accountId)

    refreshTokenService.sweepExpired()

    assertFalse(tokens.existsById(hash(stale)))
    assertTrue(tokens.existsById(hash(live)))
  }

  private fun assertRotated(
    rawToken: String,
    service: RefreshTokenService = refreshTokenService,
  ): RefreshTokenService.Rotation.Rotated {
    return assertInstanceOf(
      RefreshTokenService.Rotation.Rotated::class.java,
      service.rotate(rawToken)
    )
  }

  /** What Spring does for the bean. */
  private fun withOwnTransactions(service: RefreshTokenService): RefreshTokenService {
    val proxies = ProxyFactory(service).apply {
      isProxyTargetClass = true
      addAdvice(TransactionInterceptor(transactions as TransactionManager, AnnotationTransactionAttributeSource()))
    }
    return proxies.proxy as RefreshTokenService
  }

  private fun check(rawToken: String): Int {
    return gameLoginController.check(
      GameLoginController.RefreshRequest(refreshToken = rawToken),
      MockHttpServletRequest()
    ).statusCode.value()
  }

  private fun newAccount(): Account {
    return accounts.save(Account())
  }

  /** A row the service would never write, so that the expiry and sweep branches can be reached. */
  private fun plantToken(accountId: Long, expiresAt: LocalDateTime): String {
    val token = SecureTokens.randomToken()

    tokens.save(
      RefreshToken(
        tokenHash = hash(token),
        accountId = accountId,
        familyId = SecureTokens.randomToken(16),
        expiresAt = expiresAt
      )
    )

    return token
  }

  private fun familyOf(rawToken: String): String {
    return tokens.findById(hash(rawToken)).orElseThrow().familyId
  }

  private fun hash(rawToken: String): String {
    return SecureTokens.base64Url(SecureTokens.sha256(rawToken))
  }
}
