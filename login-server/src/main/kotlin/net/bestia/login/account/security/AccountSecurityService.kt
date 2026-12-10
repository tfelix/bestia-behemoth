package net.bestia.login.account.security

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.login.account.AccountRepository
import net.bestia.login.account.loginmethod.CredentialRole
import net.bestia.login.account.loginmethod.WebAuthnCredential
import net.bestia.login.account.loginmethod.WebAuthnCredentialRepository
import net.bestia.login.gamelogin.BrowserLoginService
import net.bestia.login.recovery.PendingRecoveryService
import net.bestia.login.recovery.RecoveryCodeService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * What the account security page may see and change. Every call is authorized by a signed-in login session,
 * presented by the browser it is bound to, whose passkey is an owner's.
 */
@Service
class AccountSecurityService(
  private val browserLogin: BrowserLoginService,
  private val accounts: AccountRepository,
  private val credentials: WebAuthnCredentialRepository,
  private val recoveryCodes: RecoveryCodeService,
  private val pendingRecoveries: PendingRecoveryService,
  private val securityLog: AccountSecurityLog
) {

  @Transactional(readOnly = true)
  fun overview(sessionId: String, browserBinding: String?): AccountSecurityOverview {
    val owner = requireOwner(sessionId, browserBinding)
    val account = accounts.findById(owner.accountId).orElseThrow {
      AccountSecurityException("Account ${owner.accountId} no longer exists")
    }
    val pending = pendingRecoveries.pendingFor(owner.accountId)

    return AccountSecurityOverview(
      displayName = account.displayName,
      passkeys = credentials.findAllByAccountId(owner.accountId).sortedBy { it.createdAt }.map { passkey ->
        AccountSecurityOverview.Passkey(
          id = passkey.id,
          label = passkey.label,
          role = passkey.role,
          synced = passkey.backupEligible,
          createdAt = instantOf(passkey.createdAt),
          lastUsedAt = passkey.lastUsedAt?.let(::instantOf),
          expiresAt = passkey.expiresAt?.let(::instantOf),
          current = passkey.id == owner.credential.id,
          recovery = passkey.id == pending?.credentialId
        )
      },
      hasRecoveryCode = recoveryCodes.hasUnused(owner.accountId),
      recoveryPendingUntil = pending?.completesAt?.let(::instantOf),
      events = securityLog.recent(owner.accountId).map { event ->
        AccountSecurityOverview.Event(
          type = event.type,
          at = instantOf(event.createdAt),
          passkeyId = event.credentialId,
          client = event.client
        )
      }
    )
  }

  /** A blank [label] clears the name. */
  @Transactional
  fun rename(sessionId: String, browserBinding: String?, passkeyId: Long, label: String?) {
    val owner = requireOwner(sessionId, browserBinding)
    val passkey = requirePasskeyOf(owner, passkeyId)

    passkey.label = normalizeLabel(label)
    credentials.save(passkey)
    securityLog.record(owner.accountId, SecurityEventType.PASSKEY_RENAMED, passkey.id)
  }

  /**
   * Not the passkey the page was signed in with, so an owner passkey always remains, and not the recovery's,
   * which is stopped with [cancelRecovery] instead.
   */
  @Transactional
  fun remove(sessionId: String, browserBinding: String?, passkeyId: Long) {
    val owner = requireOwner(sessionId, browserBinding)
    val passkey = requirePasskeyOf(owner, passkeyId)

    if (passkey.id == owner.credential.id) {
      throw AccountSecurityException("Passkey ${passkey.id} signed this session in")
    }

    if (pendingRecoveries.pendingFor(owner.accountId)?.credentialId == passkey.id) {
      throw AccountSecurityException("Passkey ${passkey.id} belongs to a waiting recovery")
    }

    credentials.delete(passkey)
    securityLog.record(owner.accountId, SecurityEventType.PASSKEY_REMOVED, passkey.id)
    LOG.info { "Account ${owner.accountId} removed passkey ${passkey.id}" }
  }

  /** Replaces the recovery code and answers the new one, the only time it is shown. */
  @Transactional
  fun reissueRecoveryCode(sessionId: String, browserBinding: String?): IssuedRecoveryCode {
    val owner = requireOwner(sessionId, browserBinding)
    val code = recoveryCodes.reissue(owner.accountId)
    securityLog.record(owner.accountId, SecurityEventType.RECOVERY_CODE_ISSUED, owner.credential.id)

    return IssuedRecoveryCode(owner.credential.account.displayName, code)
  }

  /** Stops the account's waiting recovery and answers the recovery code that replaces the one it spent. */
  @Transactional
  fun cancelRecovery(sessionId: String, browserBinding: String?): IssuedRecoveryCode {
    val owner = requireOwner(sessionId, browserBinding)
    val code = pendingRecoveries.cancel(owner.accountId)
      ?: throw AccountSecurityException("Account ${owner.accountId} has no waiting recovery")

    return IssuedRecoveryCode(owner.credential.account.displayName, code)
  }

  private fun requireOwner(sessionId: String, browserBinding: String?): Owner {
    val session = browserLogin.requireAuthenticated(sessionId, browserBinding)
    val accountId = session.accountId
      ?: throw AccountSecurityException("Authenticated session carries no account")
    val credential = session.credentialId?.let { credentials.findById(it).orElse(null) }
      ?: throw AccountSecurityException("Session's passkey no longer exists")

    if (credential.role != CredentialRole.OWNER) {
      throw AccountSecurityException("Passkey ${credential.id} is not an owner's")
    }

    return Owner(accountId, credential)
  }

  private fun requirePasskeyOf(owner: Owner, passkeyId: Long): WebAuthnCredential {
    return credentials.findById(passkeyId).orElse(null)
      ?.takeIf { it.account.id == owner.accountId }
      ?: throw AccountSecurityException("Passkey $passkeyId is not on account ${owner.accountId}")
  }

  private fun normalizeLabel(label: String?): String? {
    val trimmed = label?.trim()?.takeIf { it.isNotEmpty() } ?: return null

    if (trimmed.length > MAX_LABEL_LENGTH || trimmed.any { it.isISOControl() }) {
      throw AccountSecurityException("Passkey label is too long or holds control characters")
    }

    return trimmed
  }

  private fun instantOf(time: LocalDateTime): Instant {
    return time.atZone(ZoneId.systemDefault()).toInstant()
  }

  private data class Owner(val accountId: Long, val credential: WebAuthnCredential)

  companion object {
    private val LOG = KotlinLogging.logger { }
    private const val MAX_LABEL_LENGTH = 64
  }
}
