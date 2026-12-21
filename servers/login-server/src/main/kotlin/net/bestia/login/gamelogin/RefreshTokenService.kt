package net.bestia.login.gamelogin

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.login.metrics.LoginMetrics
import net.bestia.login.util.SecureTokens
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * Issues and rotates the tokens that let a client skip the browser on its next start.
 *
 * The expiry slides: a successor gets a full lifetime rather than inheriting the expiry of the token
 * it replaces, so a player who keeps playing is never sent back to the passkey ceremony. The bound
 * on a stolen token is not its age but the replay check below - as soon as the real client refreshes,
 * one of the two presents a spent token and the family dies for both.
 */
@Service
class RefreshTokenService(
  private val tokens: RefreshTokenRepository,
  private val config: GameLoginConfig,
  private val metrics: LoginMetrics = LoginMetrics()
) {

  sealed interface Rotation {

    data class Rotated(
      val token: String,
      val accountId: Long
    ) : Rotation

    /**
     * Unknown, expired, revoked or already spent. Which of those it was stays in the log: telling
     * the caller apart would let it probe the table, and the client's response is the same either
     * way - throw the token away and open the browser.
     */
    data object Refused : Rotation
  }

  /** Starts a new family. Returns the raw token, which exists in that form only here and in transit. */
  @Transactional
  fun issueForNewSession(accountId: Long, client: LoginClient = LoginClient.GAME): String {
    return issue(accountId, SecureTokens.randomToken(FAMILY_ID_BYTES), client)
  }

  /**
   * Spends the presented token and hands back its successor.
   *
   * Deliberately returns a [Rotation] instead of throwing on refusal: the replay branch *writes* -
   * it revokes the family - and an exception thrown from inside this transaction would leave whether
   * that revocation survives resting on Spring's default rollback rules.
   */
  @Transactional
  fun rotate(rawToken: String, client: LoginClient = LoginClient.GAME): Rotation {
    val now = LocalDateTime.now()
    val tokenHash = hash(rawToken)

    // Checked before anything is spent: a web client token sent to the game's endpoint is refused and stays usable.
    val presented = tokens.findById(tokenHash).orElse(null)
    if (presented != null && presented.client != client) {
      LOG.debug { "Refused a ${presented.client} refresh token presented as $client" }
      metrics.refreshRefused(LoginMetrics.RefreshRefusal.WRONG_CLIENT)
      return Rotation.Refused
    }

    if (tokens.consume(tokenHash, now) != 1) {
      return refuse(tokenHash, now)
    }

    val consumed = tokens.findById(tokenHash).orElse(null)
      ?: return Rotation.Refused

    metrics.refreshRotated()

    return Rotation.Rotated(
      token = issue(consumed.accountId, consumed.familyId, consumed.client),
      accountId = consumed.accountId
    )
  }

  /** Ends every standing session the account has. Part of [net.bestia.login.account.AccountSessionTerminator]. */
  @Transactional
  fun revokeAllForAccount(accountId: Long): Int {
    val revoked = tokens.revokeAllForAccount(accountId, LocalDateTime.now())

    if (revoked > 0) {
      metrics.refreshRevoked(LoginMetrics.RefreshRevocation.ACCOUNT_TERMINATED)
      LOG.info { "Revoked $revoked refresh token(s) for account $accountId" }
    }

    return revoked
  }

  /**
   * Ends the one chain the presented token belongs to, and reports whether it named anything. Used by
   * a client signing out, which knows its own token and has no business ending the sessions of the
   * player's other machines.
   */
  @Transactional
  fun revokeFamilyOf(rawToken: String): Boolean {
    val presented = tokens.findById(hash(rawToken)).orElse(null) ?: return false
    val revoked = tokens.revokeFamily(presented.familyId, LocalDateTime.now())
    metrics.refreshRevoked(LoginMetrics.RefreshRevocation.SIGN_OUT)

    LOG.info { "Signed out account ${presented.accountId}, revoking $revoked token(s) in one chain" }

    return true
  }

  /**
   * The account [rawToken] belongs to if [rotate] would take it, without spending it. Null for every
   * kind of refusal, for the reason [Rotation.Refused] does not tell them apart.
   */
  @Transactional(readOnly = true)
  fun accountOfUsable(rawToken: String, client: LoginClient = LoginClient.GAME): Long? {
    val presented = tokens.findById(hash(rawToken)).orElse(null) ?: return null
    val usable = presented.client == client &&
            presented.consumedAt == null &&
            presented.revokedAt == null &&
            presented.expiresAt.isAfter(LocalDateTime.now())

    return if (usable) presented.accountId else null
  }

  @Transactional(readOnly = true)
  fun usableCountFor(accountId: Long): Long {
    return tokens.countByAccountIdAndRevokedAtIsNullAndConsumedAtIsNull(accountId)
  }

  private fun issue(accountId: Long, familyId: String, client: LoginClient): String {
    val token = SecureTokens.randomToken()
    metrics.tokenIssued(LoginMetrics.TokenType.REFRESH)

    tokens.save(
      RefreshToken(
        tokenHash = hash(token),
        accountId = accountId,
        familyId = familyId,
        expiresAt = LocalDateTime.now().plusDays(config.refreshTokenDays),
        client = client,
      )
    )

    return token
  }

  /**
   * A token that exists but could not be claimed because it was already spent is the one case worth
   * acting on: the legitimate client rotated it, so whoever is presenting it now kept a copy. Which
   * of the two is the thief is unknowable, so the family goes and both sign in again.
   */
  private fun refuse(tokenHash: String, now: LocalDateTime): Rotation {
    val presented = tokens.findById(tokenHash).orElse(null)

    if (presented == null) {
      LOG.debug { "Refused an unknown refresh token" }
      metrics.refreshRefused(LoginMetrics.RefreshRefusal.UNKNOWN)
      return Rotation.Refused
    }

    if (presented.consumedAt != null && presented.revokedAt == null) {
      val revoked = tokens.revokeFamily(presented.familyId, now)
      metrics.refreshReused()
      LOG.warn {
        "Refresh token for account ${presented.accountId} was presented after being spent - " +
                "revoked $revoked token(s) in its family"
      }
    } else {
      LOG.debug { "Refused a refresh token for account ${presented.accountId}: revoked or expired" }
      metrics.refreshRefused(LoginMetrics.RefreshRefusal.REVOKED_OR_EXPIRED)
    }

    return Rotation.Refused
  }

  private fun hash(rawToken: String): String {
    return SecureTokens.base64Url(SecureTokens.sha256(rawToken))
  }

  @Scheduled(fixedDelayString = "PT1H")
  @Transactional
  fun sweepExpired() {
    metrics.sweep(LoginMetrics.SweepJob.REFRESH_TOKEN) {
      val removed = tokens.deleteExpired(LocalDateTime.now())
      if (removed > 0) {
        LOG.debug { "Swept $removed expired refresh tokens" }
      }
      removed
    }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** Only has to be unique among live families, not unguessable - it never leaves the server. */
    private const val FAMILY_ID_BYTES = 16
  }
}
