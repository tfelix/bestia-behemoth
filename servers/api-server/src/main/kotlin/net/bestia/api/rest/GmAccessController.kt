package net.bestia.api.rest

import net.bestia.account.Authority
import net.bestia.api.auth.WebClientAuthFilter.Companion.ACCOUNT_ID
import net.bestia.api.bus.LoginClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * What the signed-in account may do as a GM, so the app shows a GM only the screens they can use. Asked of the login
 * server on every call, which owns the roles. Every GM endpoint checks again: this only decides what to show.
 */
@RestController
@RequestMapping("/v1/web-client/gm/access")
class GmAccessController(
  private val login: LoginClient,
) {

  data class GmAccess(val kick: Boolean, val ban: Boolean, val bugReports: Boolean, val gameLog: Boolean)

  @GetMapping
  fun access(@RequestAttribute(ACCOUNT_ID) accountId: Long): GmAccess {
    return GmAccess(
      kick = login.holds(accountId, Authority.KICK),
      ban = login.holds(accountId, Authority.BAN),
      bugReports = login.holds(accountId, Authority.BUG_REPORTS),
      gameLog = login.holds(accountId, Authority.GAME_LOG),
    )
  }
}
