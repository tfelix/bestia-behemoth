package net.bestia.login.recovery

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.account.KickReason
import net.bestia.login.account.AccountLoginGuard
import net.bestia.login.account.AccountRepository
import net.bestia.login.account.AccountSessionTerminator
import net.bestia.login.account.DisplayNames
import net.bestia.login.account.security.AccountSecurityLog
import net.bestia.login.account.security.SecurityEventType
import net.bestia.login.metrics.LoginMetrics
import net.bestia.login.webauthn.WebAuthnException
import net.bestia.login.webauthn.WebAuthnRegistrationService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * The way back in for a player who has lost every passkey.
 *
 * A code does not by itself sign anyone in: it opens a registration ceremony, and the passkey made there only works
 * once [PendingRecoveryService] has waited out `account.recovery-wait`. The code is spent when that passkey is
 * stored, not before: a player who closes the browser's dialog has no other way back in.
 */
@Service
class AccountRecoveryService(
  private val accounts: AccountRepository,
  private val recoveryCodeService: RecoveryCodeService,
  private val registrationService: WebAuthnRegistrationService,
  private val accountLoginGuard: AccountLoginGuard,
  private val accountSessionTerminator: AccountSessionTerminator,
  private val securityLog: AccountSecurityLog,
  private val metrics: LoginMetrics = LoginMetrics()
) {

  @Transactional
  fun startRecovery(
    displayName: String,
    recoveryCode: String,
    loginSessionIdHash: String
  ): WebAuthnRegistrationService.StartedCeremony {
    val account = DisplayNames.normalizeOrNull(displayName)?.let { accounts.findByDisplayName(it) }

    // One failure for a wrong name and a wrong code alike, so the endpoint cannot be used to find
    // out which display names exist.
    if (account == null || !recoveryCodeService.matches(account.id, recoveryCode)) {
      LOG.info { "Rejected recovery attempt for display name of length ${displayName.trim().length}" }
      metrics.recovery(LoginMetrics.RecoveryResult.REJECTED)
      throw WebAuthnException("Recovery failed")
    }

    accountLoginGuard.denialReason(account)?.let { reason ->
      LOG.info { "Refusing recovery: $reason" }
      metrics.recovery(LoginMetrics.RecoveryResult.BANNED)
      throw WebAuthnException("Recovery failed")
    }

    LOG.warn { "Account ${account.id} is being recovered with a recovery code" }
    metrics.recovery(LoginMetrics.RecoveryResult.STARTED)

    // A player recovering has lost control of their passkeys, so a client still resuming this account
    // without one is as likely to be whoever took them as the owner. Done on the accepted code rather
    // than on the finished ceremony: the code is the part that proves this came from the owner's own
    // records, and waiting would leave the thief's session alive through a recovery that failed.
    // It also sends the owner, if the owner is not the one recovering, back through the passkey page, which
    // shows the recovery and offers to cancel it.
    accountSessionTerminator.terminate(account.id, KickReason.RECOVERED)
    securityLog.record(account.id, SecurityEventType.RECOVERY_CODE_USED)

    return registrationService.startCredentialRegistration(
      accountId = account.id,
      loginSessionIdHash = loginSessionIdHash,
      recovery = true
    )
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
