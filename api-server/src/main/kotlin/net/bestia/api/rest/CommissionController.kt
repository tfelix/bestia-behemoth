package net.bestia.api.rest

import net.bestia.api.auth.CompanionAuthFilter.Companion.ACCOUNT_ID
import net.bestia.api.bus.ZoneClient
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

/**
 * The blackboard commissions of a master, posted and signed as if at the board of its home town. Not cached: hand-ins
 * and kills move them all the time. See "The Broker's Wire" on the companion app page of the design docs.
 */
@RestController
@RequestMapping("/v1/companion/masters/{masterId}/commissions")
class CommissionController(private val zone: ZoneClient) {

  data class Board(val commissions: List<Commission>, val destinations: List<Destination>, val workers: List<Worker>)

  /** One of the master's bestias that stands at a board now and can post and sign there. */
  data class Worker(val playerBestiaId: Long, val name: String, val placeName: String)

  data class Destination(val settlement: Int, val name: String)

  /** [titleArgs] hold an item as `item:<identifier>` and a species as `species:<identifier>`. */
  data class Commission(
    val questId: Long,
    val kind: String,
    val status: String,
    val role: String,
    val titleKey: String,
    val titleArgs: Map<String, String>,
    val suggestedLevel: Int,
    val deadlineEpochMs: Long,
    val posterName: String,
    val coinsEach: Long,
    val coins: Long,
    val exp: Long,
    val assigned: Boolean,
    val taken: Boolean,
    val stake: Long,
    val jobMinutes: Int,
    val progress: Int,
    val required: Int,
    val workerName: String?,
    val workerBestiaId: Long?,
    val destinationName: String?,
    val destinationEastMetres: Double?,
    val destinationNorthMetres: Double?,
  )

  /**
   * [kind] is `GATHER` (item, amount, coins each), `BOUNTY` (species, amount, coins each), `BOSS` (lair, reward, and a
   * job time for one hunter), `OUTLAW` (target name, reward) or `BODYGUARD` (destination, job time, reward).
   */
  data class CommissionOrder(
    val kind: String,
    val days: Int,
    val amount: Int = 1,
    val coinsEach: Long = 0,
    val reward: Long = 0,
    val itemId: Long? = null,
    val speciesId: Long? = null,
    val lairFeatureId: Long? = null,
    val targetName: String? = null,
    val destination: Int? = null,
    val jobMinutes: Int? = null,
    /** One of the master's bestias at a board, which posts there; without it the master posts at its home town. */
    val playerBestiaId: Long? = null,
  )

  @GetMapping
  fun list(@RequestAttribute(ACCOUNT_ID) accountId: Long, @PathVariable masterId: Long): Board {
    val board = zone.ask(accountId, ZoneQuery.Commissions(masterId)).answerOrThrow<ZoneAnswer.Commissions>()

    return Board(
      board.commissions.map {
        Commission(
          it.questId, it.kind, it.status, it.role, it.titleKey, it.titleArgs, it.suggestedLevel, it.deadlineEpochMs,
          it.posterName, it.coinsEach, it.coins, it.exp, it.assigned, it.taken, it.stake, it.jobMinutes, it.progress,
          it.required, it.workerName, it.workerBestiaId, it.destinationName, it.destinationEastMetres, it.destinationNorthMetres,
        )
      },
      board.destinations.map { (settlement, name) -> Destination(settlement, name) }.sortedBy { it.name },
      board.workers.map { Worker(it.playerBestiaId, it.name, it.placeName) },
    )
  }

  /**
   * Posts a commission, paid from the master's bag. 402: the bag holds too little. 409: the master has as many
   * commissions open as the boards allow. 422: the board refuses it; the body names the game's reason.
   */
  @PostMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  fun post(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @RequestHeader("Idempotency-Key") idempotencyKey: String,
    @RequestBody order: CommissionOrder,
  ) {
    val query = ZoneQuery.PostCommission(
      masterId, order.kind, order.days, order.amount, order.coinsEach, order.reward, order.itemId, order.speciesId,
      order.lairFeatureId, order.targetName, order.destination, order.jobMinutes, order.playerBestiaId,
    )
    refuseIfNot(zone.ask(accountId, query, idempotencyKey.take(MAX_KEY_LENGTH)).answerOrThrow())
  }

  /**
   * Signs a commission: the master at its home town, or with [bestiaId] that bestia at the board it stands at. An
   * assigned one takes its collateral at once: 402 when the purse holds too little.
   */
  @PutMapping("/{questId}/sign")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  fun sign(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @PathVariable questId: Long,
    @RequestParam(required = false) bestiaId: Long?,
  ) {
    refuseIfNot(zone.ask(accountId, ZoneQuery.SignCommission(masterId, questId, bestiaId)).answerOrThrow())
  }

  /** Withdraws one of the master's own commissions; one somebody took on is called off by paying its reward. */
  @PutMapping("/{questId}/withdraw")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  fun withdraw(@RequestAttribute(ACCOUNT_ID) accountId: Long, @PathVariable masterId: Long, @PathVariable questId: Long) {
    refuseIfNot(zone.ask(accountId, ZoneQuery.WithdrawCommission(masterId, questId)).answerOrThrow())
  }

  /** Gives a signed commission up. For an assigned one that costs the whole collateral and honor. */
  @DeleteMapping("/{questId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  fun abandon(@RequestAttribute(ACCOUNT_ID) accountId: Long, @PathVariable masterId: Long, @PathVariable questId: Long) {
    refuseIfNot(zone.ask(accountId, ZoneQuery.AbandonCommission(masterId, questId)).answerOrThrow())
  }

  private fun refuseIfNot(done: ZoneAnswer.CommissionDone) {
    val refusal = done.refusal ?: return
    val status = when (refusal) {
      "BLACKBOARD_CANNOT_AFFORD", "COMMISSION_CANNOT_AFFORD_COLLATERAL" -> HttpStatus.PAYMENT_REQUIRED
      "BLACKBOARD_POSTING_LIMIT", "QUEST_TAKEN", "QUEST_CLOSED", "QUEST_LOG_FULL" -> HttpStatus.CONFLICT
      else -> HttpStatus.UNPROCESSABLE_ENTITY
    }
    throw ResponseStatusException(status, refusal)
  }

  private companion object {
    const val MAX_KEY_LENGTH = 64
  }
}
