package net.bestia.api.rest

import net.bestia.account.Authority
import net.bestia.api.auth.WebClientAuthFilter.Companion.ACCOUNT_ID
import net.bestia.api.bus.LoginClient
import net.bestia.api.bus.ZoneClient
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

/** The game log and the numbers of the running world, for GMs holding [Authority.GAME_LOG]. */
@RestController
@RequestMapping("/v1/web-client/gm")
class GmGameLogController(
  private val login: LoginClient,
  private val zone: ZoneClient,
) {

  /**
   * Newest first. Every parameter narrows the search; without a master, an item or an instance it covers the last day
   * unless [fromEpochMs] says otherwise. [beforeEpochMs] and [beforeId] name the last row of the page before.
   */
  @GetMapping("/game-log")
  fun search(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @RequestParam master: String?,
    @RequestParam item: String?,
    @RequestParam instance: Long?,
    @RequestParam kind: String?,
    @RequestParam fromEpochMs: Long?,
    @RequestParam toEpochMs: Long?,
    @RequestParam beforeEpochMs: Long?,
    @RequestParam beforeId: Long?,
  ): ZoneAnswer.GameLogPage {
    login.require(accountId, Authority.GAME_LOG)
    if ((beforeEpochMs == null) != (beforeId == null)) {
      throw ResponseStatusException(HttpStatus.BAD_REQUEST, "beforeEpochMs and beforeId belong together")
    }

    val query = ZoneQuery.GameLog(
      masterName = master?.trim()?.ifEmpty { null },
      item = item?.trim()?.ifEmpty { null },
      itemInstanceId = instance,
      kind = kind?.ifEmpty { null },
      fromEpochMs = fromEpochMs,
      toEpochMs = toEpochMs,
      before = if (beforeEpochMs != null && beforeId != null) ZoneQuery.GameLog.Row(beforeEpochMs, beforeId) else null,
    )
    return zone.ask(accountId, query).answerOrThrow<ZoneAnswer.GameLogPage>()
  }

  @GetMapping("/world-records")
  fun worldRecords(@RequestAttribute(ACCOUNT_ID) accountId: Long): ZoneAnswer.WorldRecords {
    login.require(accountId, Authority.GAME_LOG)

    return zone.ask(accountId, ZoneQuery.WorldRecords).answerOrThrow<ZoneAnswer.WorldRecords>()
  }
}
