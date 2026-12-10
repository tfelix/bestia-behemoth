package net.bestia.login.recovery

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.account.KickReason
import net.bestia.login.account.AccountConfig
import net.bestia.login.account.AccountSessionTerminator
import net.bestia.login.account.loginmethod.WebAuthnCredentialRepository
import net.bestia.login.account.security.AccountSecurityLog
import net.bestia.login.account.security.SecurityEventType
import net.bestia.login.metrics.LoginMetrics
import net.bestia.login.webauthn.RecoveryPendingException
import net.bestia.login.webauthn.UnknownCredentialException
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * The wait between a recovery and its effect. The passkey made with the code only works once
 * `account.recovery-wait` has passed, and until then the account's other passkeys still sign in and can
 * cancel it. A stolen recovery code is then a notice to the owner, not a takeover.
 */
@Service
class PendingRecoveryService(
  private val recoveries: AccountRecoveryRepository,
  private val credentials: WebAuthnCredentialRepository,
  private val recoveryCodes: RecoveryCodeService,
  private val accountSessionTerminator: AccountSessionTerminator,
  private val securityLog: AccountSecurityLog,
  private val config: AccountConfig,
  private val metrics: LoginMetrics = LoginMetrics()
) {

  /**
   * Starts the wait for [credentialId], made with a recovery code. A recovery already waiting on the account is
   * dropped with its passkey. Answers when the passkey becomes usable, or null when there is no wait.
   */
  @Transactional
  fun open(accountId: Long, credentialId: Long): LocalDateTime? {
    recoveries.findById(accountId).ifPresent(::discard)

    val now = LocalDateTime.now()
    val recovery = recoveries.save(
      AccountRecovery(
        accountId = accountId,
        credentialId = credentialId,
        startedAt = now,
        completesAt = now.plus(config.recoveryWait)
      )
    )
    securityLog.record(accountId, SecurityEventType.RECOVERY_PENDING, credentialId)

    if (isDue(recovery, now)) {
      complete(recovery)
      return null
    }

    return recovery.completesAt
  }

  @Transactional(readOnly = true)
  fun pendingFor(accountId: Long): AccountRecovery? {
    return recoveries.findById(accountId).orElse(null)
  }

  /**
   * Refuses a sign-in with [credentialId] that the account's recovery does not allow: the recovery's own passkey
   * before the wait is over, and every other passkey after it, even when [completeDue] has not run yet. The
   * recovery's passkey signing in after the wait completes the recovery on the spot, before its session exists.
   */
  @Transactional
  fun admitSignIn(accountId: Long, credentialId: Long) {
    val recovery = recoveries.findById(accountId).orElse(null) ?: return
    val due = isDue(recovery, LocalDateTime.now())

    when {
      recovery.credentialId != credentialId && due -> throw UnknownCredentialException()
      recovery.credentialId != credentialId -> return
      due -> complete(recovery)
      else -> throw RecoveryPendingException(recovery.completesAt)
    }
  }

  /**
   * Stops the recovery waiting on [accountId] and answers a new recovery code, or null when none waits. The old
   * code went to whoever started the recovery, together with its passkey.
   */
  @Transactional
  fun cancel(accountId: Long): String? {
    val recovery = recoveries.findById(accountId).orElse(null) ?: return null

    discard(recovery)
    securityLog.record(accountId, SecurityEventType.RECOVERY_CANCELLED, recovery.credentialId)
    metrics.recovery(LoginMetrics.RecoveryResult.CANCELLED)
    LOG.warn { "Recovery of account $accountId was cancelled by its owner" }

    val code = recoveryCodes.reissue(accountId)
    securityLog.record(accountId, SecurityEventType.RECOVERY_CODE_ISSUED)

    return code
  }

  @Scheduled(fixedDelayString = "PT1M")
  @Transactional
  fun completeDue() {
    recoveries.findAllByCompletesAtLessThanEqual(LocalDateTime.now()).forEach(::complete)
  }

  private fun isDue(recovery: AccountRecovery, now: LocalDateTime): Boolean {
    return !recovery.completesAt.isAfter(now)
  }

  private fun discard(recovery: AccountRecovery) {
    recoveries.delete(recovery)
    credentials.deleteById(recovery.credentialId)
  }

  private fun complete(recovery: AccountRecovery) {
    recoveries.delete(recovery)
    val removed = credentials.deleteAllByAccountIdAndIdNot(recovery.accountId, recovery.credentialId)

    // Whoever signed in with the old passkeys during the wait loses that session with them.
    accountSessionTerminator.terminate(recovery.accountId, KickReason.RECOVERED)

    securityLog.record(recovery.accountId, SecurityEventType.RECOVERY_COMPLETED, recovery.credentialId)
    metrics.recovery(LoginMetrics.RecoveryResult.COMPLETED)
    LOG.warn { "Recovery of account ${recovery.accountId} completed and removed its $removed other credential(s)" }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
