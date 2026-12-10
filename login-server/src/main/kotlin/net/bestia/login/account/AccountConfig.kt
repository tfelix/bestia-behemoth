package net.bestia.login.account

import net.bestia.account.Role
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * Registration is unauthenticated, so [signUpRole] is handed to whoever signs up next, not to a
 * chosen account. Raising it above [Role.USER] is only ever safe on a host nobody else can reach,
 * which is what the `dev` profile assumes.
 */
@ConfigurationProperties(prefix = "account")
data class AccountConfig(
  val signUpRole: Role,

  /**
   * How long a recovery waits before its new passkey works and the old ones stop. An owner who still has a
   * passkey can cancel in that time, so a stolen recovery code is not an instant takeover.
   */
  val recoveryWait: Duration = Duration.ofHours(72),

  val securityEventRetentionDays: Long = 180
)
