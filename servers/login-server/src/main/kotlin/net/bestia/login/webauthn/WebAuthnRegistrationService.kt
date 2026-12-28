package net.bestia.login.webauthn

import com.yubico.webauthn.FinishRegistrationOptions
import com.yubico.webauthn.RelyingPartyV2
import com.yubico.webauthn.StartRegistrationOptions
import com.yubico.webauthn.data.AuthenticatorSelectionCriteria
import com.yubico.webauthn.data.PublicKeyCredential
import com.yubico.webauthn.data.PublicKeyCredentialCreationOptions
import com.yubico.webauthn.data.ResidentKeyRequirement
import com.yubico.webauthn.data.UserIdentity
import com.yubico.webauthn.data.UserVerificationRequirement
import com.yubico.webauthn.exception.RegistrationFailedException
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.account.Role
import net.bestia.login.account.Account
import net.bestia.login.account.AccountConfig
import net.bestia.login.account.AccountRepository
import net.bestia.login.account.DisplayNames
import net.bestia.login.account.loginmethod.WebAuthnCredential
import net.bestia.login.account.loginmethod.WebAuthnCredentialRepository
import net.bestia.login.account.security.AccountSecurityLog
import net.bestia.login.account.security.SecurityEventType
import net.bestia.login.metrics.LoginMetrics
import net.bestia.login.recovery.PendingRecoveryService
import net.bestia.login.recovery.RecoveryCodeService
import net.bestia.login.terms.TermsOfUse
import net.bestia.login.util.SecureTokens
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime
import com.yubico.webauthn.data.ByteArray as WebAuthnBytes

@Service
class WebAuthnRegistrationService(
  private val relyingParty: RelyingPartyV2<StoredCredential>,
  private val ceremonyStore: CeremonyStore,
  private val accounts: AccountRepository,
  private val users: WebAuthnUserRepository,
  private val credentials: WebAuthnCredentialRepository,
  private val recoveryCodeService: RecoveryCodeService,
  private val pendingRecoveries: PendingRecoveryService,
  private val securityLog: AccountSecurityLog,
  private val webAuthnConfig: WebAuthnConfig,
  private val accountConfig: AccountConfig,
  private val metrics: LoginMetrics = LoginMetrics()
) {

  /**
   * Begins creating a brand new account. Nothing is written to `account` yet: doing so before the
   * credential verifies would make this an unauthenticated way to fill the table with names.
   */
  @Transactional
  fun startAccountRegistration(
    displayName: String,
    acceptedTermsVersion: String?,
    loginSessionIdHash: String?
  ): StartedCeremony {
    if (acceptedTermsVersion != TermsOfUse.VERSION) {
      throw TermsNotAcceptedException(acceptedTermsVersion)
    }

    val name = DisplayNames.normalizeOrNull(displayName)
      ?: throw WebAuthnException(
        "Display name must be ${DisplayNames.MIN_LENGTH}-${DisplayNames.MAX_LENGTH} ASCII letters, digits, spaces, _ or -"
      )

    if (accounts.existsByDisplayName(name)) {
      throw WebAuthnException("Display name is taken")
    }

    val userHandle = SecureTokens.randomBytes(USER_HANDLE_BYTES)
    val request = buildRequest(name, userHandle)

    val ceremonyId = ceremonyStore.startRegistration(
      type = CeremonyType.REGISTRATION,
      request = request,
      loginSessionIdHash = loginSessionIdHash,
      pendingName = name,
      pendingHandle = userHandle,
      pendingTermsVersion = acceptedTermsVersion,
      accountId = null
    )

    return StartedCeremony(ceremonyId, request)
  }

  /**
   * Begins adding another passkey or security key to an account that already exists, or, with [recovery], the
   * passkey that replaces all others once the recovery wait is over.
   */
  @Transactional
  fun startCredentialRegistration(
    accountId: Long,
    loginSessionIdHash: String? = null,
    recovery: Boolean = false
  ): StartedCeremony {
    val account = accounts.findById(accountId).orElseThrow {
      WebAuthnException("No such account")
    }

    val user = users.findById(accountId).orElseThrow {
      WebAuthnException("Account has no WebAuthn identity")
    }

    val request = buildRequest(account.displayName ?: FALLBACK_DISPLAY_NAME, user.userHandle)

    val ceremonyId = ceremonyStore.startRegistration(
      type = if (recovery) CeremonyType.RECOVERY else CeremonyType.ADD_CREDENTIAL,
      request = request,
      loginSessionIdHash = loginSessionIdHash,
      pendingName = null,
      pendingHandle = null,
      accountId = accountId
    )

    return StartedCeremony(ceremonyId, request)
  }

  /**
   * Verifies the authenticator's response and only then materializes whatever the ceremony was
   * for. Account creation and credential storage share one transaction, so a half-created account
   * cannot survive a failure partway through.
   *
   * Only a ceremony of an [accepted] type is finished, and [authorize] may refuse it before anything is
   * written: each endpoint finishes only what it started.
   */
  // Yubico marks its experimental API as deprecated. See [RelyingPartyFactory] for why it is used.
  @Suppress("DEPRECATION")
  @Transactional
  fun finishRegistration(
    ceremonyId: String,
    credentialJson: String,
    accepted: Set<CeremonyType>,
    authorize: (WebAuthnCeremony) -> Unit = {}
  ): FinishedRegistration {
    val taken = ceremonyStore.takeRegistration(ceremonyId, accepted)
    authorize(taken.ceremony)

    val response = try {
      PublicKeyCredential.parseRegistrationResponseJson(credentialJson)
    } catch (e: Exception) {
      throw WebAuthnException("Malformed registration response", e)
    }

    val result = try {
      relyingParty.finishRegistration(
        FinishRegistrationOptions.builder()
          .request(taken.request)
          .response(response)
          .build()
      )
    } catch (e: RegistrationFailedException) {
      throw WebAuthnException("Registration ceremony failed", e)
    }

    val ceremony = taken.ceremony
    val pendingName = ceremony.pendingName

    val account: Account
    val userHandle: ByteArray

    if (pendingName != null) {
      val pendingHandle = ceremony.pendingHandle
        ?: throw WebAuthnException("Registration ceremony has a pending name but no handle")

      account = accounts.save(
        Account(role = accountConfig.signUpRole).apply {
          displayName = pendingName
          acceptedTermsVersion = ceremony.pendingTermsVersion
        }
      )

      if (accountConfig.signUpRole != Role.USER) {
        LOG.warn {
          "Account ${account.id} ('$pendingName') was created as ${accountConfig.signUpRole}. " +
            "account.sign-up-role is raised, so every registration on this host is elevated."
        }
      }

      users.save(WebAuthnUser(accountId = account.id, userHandle = pendingHandle))
      userHandle = pendingHandle
    } else {
      val accountId = ceremony.accountId
        ?: throw WebAuthnException("Registration ceremony targets neither a new nor an existing account")

      account = accounts.findById(accountId).orElseThrow {
        WebAuthnException("No such account")
      }
      userHandle = users.findById(accountId).orElseThrow {
        WebAuthnException("Account has no WebAuthn identity")
      }.userHandle
    }

    if (ceremony.ceremonyType == CeremonyType.RECOVERY && !recoveryCodeService.spend(account.id, ceremony.createdAt)) {
      throw WebAuthnException("The recovery code of this ceremony was spent or replaced meanwhile")
    }

    val stored = credentials.save(
      WebAuthnCredential(
        account = account,
        credentialId = result.keyId.id.bytes,
        publicKeyCose = result.publicKeyCose.bytes,
        // BE is only ever reported here. Miss it now and the only way to learn whether the
        // credential syncs is to make the player enrol it again.
        backupEligible = result.isBackupEligible,
        uvInitialized = result.isUserVerified,
        aaguid = result.aaguid.bytes,
        transports = StoredCredential.formatTransports(result.keyId.transports.orElse(null)),
        discoverable = result.isDiscoverable.orElse(null)
      ).apply {
        signatureCount = result.signatureCount
        backupState = result.isBackedUp
        lastUsedAt = LocalDateTime.now()
      }
    )

    LOG.info {
      "Registered credential ${stored.id} for account ${account.id} " +
        "(backupEligible=${stored.backupEligible}, discoverable=${stored.discoverable})"
    }

    val kind = when {
      pendingName != null -> LoginMetrics.RegistrationKind.ACCOUNT
      ceremony.ceremonyType == CeremonyType.RECOVERY -> LoginMetrics.RegistrationKind.RECOVERY
      else -> LoginMetrics.RegistrationKind.ADD_CREDENTIAL
    }
    metrics.registration(kind)

    var usableFrom: LocalDateTime? = null
    val recoveryCode = when (kind) {
      LoginMetrics.RegistrationKind.ACCOUNT -> {
        securityLog.record(account.id, SecurityEventType.ACCOUNT_CREATED, stored.id)
        issueRecoveryCode(account.id)
      }

      // The code just spent is gone; whoever recovers needs the next one before they leave the page.
      LoginMetrics.RegistrationKind.RECOVERY -> {
        usableFrom = pendingRecoveries.open(account.id, stored.id)
        issueRecoveryCode(account.id)
      }

      LoginMetrics.RegistrationKind.ADD_CREDENTIAL -> {
        securityLog.record(account.id, SecurityEventType.PASSKEY_ADDED, stored.id)
        null
      }
    }

    return FinishedRegistration(
      accountId = account.id,
      credentialRowId = stored.id,
      userHandle = userHandle,
      recoveryCode = recoveryCode,
      usableFrom = usableFrom,
      loginSessionIdHash = ceremony.loginSessionIdHash
    )
  }

  private fun issueRecoveryCode(accountId: Long): String {
    val code = recoveryCodeService.reissue(accountId)
    securityLog.record(accountId, SecurityEventType.RECOVERY_CODE_ISSUED)

    return code
  }

  private fun buildRequest(
    displayName: String,
    userHandle: ByteArray
  ): PublicKeyCredentialCreationOptions {
    val identity = UserIdentity.builder()
      .name(displayName)
      .displayName(displayName)
      .id(WebAuthnBytes(userHandle))
      .build()

    val selection = AuthenticatorSelectionCriteria.builder()
      // A discoverable credential is what makes login usernameless: without it the authenticator
      // cannot find the credential unless we first tell it who to look for.
      .residentKey(ResidentKeyRequirement.REQUIRED)
      // Requiring UV is what makes the passkey two factors rather than one, and is the reason it
      // can stand alone as the account's only credential.
      .userVerification(UserVerificationRequirement.REQUIRED)
      // authenticatorAttachment is left unset on purpose: pinning it to `platform` would hide
      // security keys and the phone-over-QR option from the picker.
      .build()

    // excludeCredentials is not set here. The V2 relying party fills it from
    // getCredentialDescriptorsForUserHandle, which is empty for an account that does not exist yet
    // and complete for one that does.
    return relyingParty.startRegistration(
      StartRegistrationOptions.builder()
        .user(identity)
        .authenticatorSelection(selection)
        .timeout(webAuthnConfig.ceremonyTtlSeconds * MILLIS_PER_SECOND)
        .build()
    )
  }

  data class StartedCeremony(
    val ceremonyId: String,
    val request: PublicKeyCredentialCreationOptions
  )

  data class FinishedRegistration(
    val accountId: Long,
    val credentialRowId: Long,
    val userHandle: ByteArray,
    /** Set when this ceremony created the account, or replaced a spent recovery code. */
    val recoveryCode: String?,
    /** Set for a recovery that waits: the new passkey signs in from then on, and not before. */
    val usableFrom: LocalDateTime?,
    /** Null for an account-management ceremony, which has no game login waiting on it. */
    val loginSessionIdHash: String?
  )

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** The spec caps the handle at 64 bytes; 32 is already far beyond any collision concern. */
    private const val USER_HANDLE_BYTES = 32
    private const val MILLIS_PER_SECOND = 1000L
    private const val FALLBACK_DISPLAY_NAME = "Bestia player"
  }
}
