package net.bestia.bus.contract

import com.fasterxml.jackson.annotation.JsonTypeInfo

/**
 * A GM action the api-server asks the login server to carry out, because the login server owns the accounts. The
 * acting GM travels on the [LoginRequest], so the login server checks its authority on every command.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
sealed interface LoginCommand {

  data class Kick(val targetAccountId: Long, val note: String) : LoginCommand

  /** A null [durationHours] bans for good. */
  data class Ban(val targetAccountId: Long, val note: String, val durationHours: Long?) : LoginCommand

  /**
   * Asks whether the acting account holds [authority], by its `net.bestia.account.Authority` name. Answered with
   * DONE when it does and NOT_ALLOWED when it does not, so the web client can show a GM only what they may use.
   */
  data class Holds(val authority: String) : LoginCommand
}
