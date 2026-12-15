package net.bestia.login.account.security

import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.databind.annotation.JsonNaming

/** A new recovery code with the account name it goes with, the two lines the player has to keep. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
data class IssuedRecoveryCode(
  val displayName: String?,
  val recoveryCode: String
)
