package net.bestia.login.account.security

import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.databind.annotation.JsonNaming
import net.bestia.login.account.loginmethod.CredentialRole
import net.bestia.login.gamelogin.LoginClient
import java.time.Instant

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
data class AccountSecurityOverview(
  val displayName: String?,
  val passkeys: List<Passkey>,
  val hasRecoveryCode: Boolean,
  val recoveryPendingUntil: Instant?,
  val events: List<Event>
) {

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class Passkey(
    val id: Long,
    val label: String?,
    val role: CredentialRole,
    /** Backed up by its provider (iCloud Keychain, Google Password Manager, ...), so losing one device keeps it. */
    val synced: Boolean,
    val createdAt: Instant,
    val lastUsedAt: Instant?,
    val expiresAt: Instant?,
    /** The passkey this page was signed in with. */
    val current: Boolean,
    /** Made with the recovery code; it replaces all others when [AccountSecurityOverview.recoveryPendingUntil] comes. */
    val recovery: Boolean
  )

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
  data class Event(
    val type: SecurityEventType,
    val at: Instant,
    val passkeyId: Long?,
    val client: LoginClient?
  )
}
