package net.bestia.api.rest

import net.bestia.api.auth.WebClientAuthFilter.Companion.ACCOUNT_ID
import net.bestia.api.bus.ZoneClient
import net.bestia.api.cache.AnswerCache
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

/**
 * Merging and copying a master's charts, named by their `uniqueId` from the inventory. Unlike in the game there is
 * no cast: the master may not be in the world.
 */
@RestController
@RequestMapping("/v1/web-client/masters/{masterId}/charts")
class ChartController(
  private val zone: ZoneClient,
  private val cache: AnswerCache,
) {

  /** The two charts to join; both are used up. */
  data class MergeOrder(val firstUniqueId: Long, val secondUniqueId: Long)

  /**
   * Joins two charts into a new one. 404: either chart is not carried. 400: the same chart twice, or a chart of a
   * world that no longer exists.
   */
  @PostMapping("/merge")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  fun merge(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @RequestHeader("Idempotency-Key") idempotencyKey: String,
    @RequestBody order: MergeOrder,
  ) {
    val query = ZoneQuery.MergeCharts(masterId, order.firstUniqueId, order.secondUniqueId)
    done(accountId, zone.ask(accountId, query, idempotencyKey.take(MAX_KEY_LENGTH)))
  }

  /**
   * Copies a chart onto empty paper. 403: the master has not learned Copy Chart (Cartography Lv. 2). 404: the chart
   * is not carried. 422: paper or ink is missing.
   */
  @PostMapping("/{uniqueId}/copy")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  fun copy(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @PathVariable uniqueId: Long,
    @RequestHeader("Idempotency-Key") idempotencyKey: String,
  ) {
    done(accountId, zone.ask(accountId, ZoneQuery.CopyChart(masterId, uniqueId), idempotencyKey.take(MAX_KEY_LENGTH)))
  }

  private fun done(accountId: Long, reply: BusReply) {
    if (reply.status == BusReply.Status.INVALID) throw refusal(reply.detail)
    reply.answerOrThrow<ZoneAnswer.Done>()
    // The bag changed.
    cache.forget(accountId)
  }

  /** The zone refuses with the game's error name; each gets its own status, so the app can say which it was. */
  private fun refusal(errorName: String?): ResponseStatusException {
    val status = when (errorName) {
      "SKILL_NOT_LEARNED" -> HttpStatus.FORBIDDEN
      "CHART_NOT_FOUND" -> HttpStatus.NOT_FOUND
      "SKILL_MISSING_REAGENT" -> HttpStatus.UNPROCESSABLE_ENTITY
      else -> HttpStatus.BAD_REQUEST
    }

    return ResponseStatusException(status, errorName)
  }

  private companion object {
    const val MAX_KEY_LENGTH = 64
  }
}
