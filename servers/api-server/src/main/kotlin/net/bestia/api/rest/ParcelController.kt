package net.bestia.api.rest

import net.bestia.api.auth.WebClientAuthFilter.Companion.ACCOUNT_ID
import net.bestia.api.bus.ZoneClient
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

/**
 * A master's parcels, and the post office through one of its bestias that stands at one: the app acts as that
 * bestia, from its own bag. Not cached: a parcel arrives by the clock, and no event clears a cache when it does.
 */
@RestController
@RequestMapping("/v1/web-client/masters/{masterId}/parcels")
class ParcelController(private val zone: ZoneClient) {

  /** [item] is the item's identifier, as a bag slot names it; [slotId] names the line to collect alone. */
  data class ParcelGoods(val item: String, val amount: Int, val slotId: Long)

  data class Parcel(
    val parcelId: Long,
    val senderName: String,
    val destinationName: String,
    val latestArrivalEpochMs: Long,
    val arrived: Boolean,
    val returning: Boolean,
    val goods: List<ParcelGoods>,
    /** Whether the bestia asked for may take it where it stands. */
    val collectable: Boolean,
    val codDue: Long,
  )

  /** A bestia of the master that stands at a post office. */
  data class OfficeWorker(val playerBestiaId: Long, val name: String, val officeName: String)

  data class BagLine(val playerItemId: Long, val item: String, val amount: Int)

  /** [officeName] and [bag] are set when a standing bestia was asked for. */
  data class Mailbox(val parcels: List<Parcel>, val workers: List<OfficeWorker>, val officeName: String?, val bag: List<BagLine>)

  data class CollectOrder(val playerBestiaId: Long, val slotIds: List<Long> = emptyList())

  data class SendOrder(
    val playerBestiaId: Long,
    val recipientName: String,
    val items: List<Line>,
    val gold: Long = 0,
    val codPrice: Long = 0,
    val coachOnly: Boolean = false,
  ) {
    data class Line(val playerItemId: Long, val amount: Int)
  }

  /** Soonest first. With [bestiaId], as that bestia sees them at the office it stands at. */
  @GetMapping
  fun list(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @RequestParam(required = false) bestiaId: Long?,
  ): Mailbox {
    val answer = zone.ask(accountId, ZoneQuery.Parcels(masterId, bestiaId)).answerOrThrow<ZoneAnswer.Parcels>()

    return Mailbox(
      answer.parcels.map { parcel ->
        Parcel(
          parcel.parcelId, parcel.senderName, parcel.destinationName, parcel.latestArrivalEpochMs, parcel.arrived,
          parcel.returning, parcel.goods.map { ParcelGoods(it.item, it.amount, it.slotId) }, parcel.collectable,
          parcel.codDue,
        )
      },
      answer.workers.map { OfficeWorker(it.playerBestiaId, it.name, it.officeName) },
      answer.officeName,
      answer.bag.map { BagLine(it.playerItemId, it.item, it.amount) },
    )
  }

  /**
   * The bestia takes the lines of a parcel, all of them when none are named, as far as its bag carries. 402: it
   * cannot pay the cash on delivery. 409: its bag is full. 422: anything else, the body names the game's reason.
   * With an Idempotency-Key, a retry of the same call gets the first one's answer.
   */
  @PostMapping("/{parcelId}/collect")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  fun collect(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @PathVariable parcelId: Long,
    @RequestHeader("Idempotency-Key", required = false) idempotencyKey: String?,
    @RequestBody order: CollectOrder,
  ) {
    val query = ZoneQuery.CollectParcel(masterId, order.playerBestiaId, parcelId, order.slotIds)
    refuseIfNot(zone.ask(accountId, query, idempotencyKey?.take(MAX_KEY_LENGTH)).answerOrThrow())
  }

  /** The bestia sends from its bag. 402: it cannot pay the fees. 422: anything else, by the game's reason. */
  @PostMapping("/send")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  fun send(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @RequestHeader("Idempotency-Key") idempotencyKey: String,
    @RequestBody order: SendOrder,
  ) {
    val query = ZoneQuery.SendParcel(
      masterId, order.playerBestiaId, order.recipientName,
      order.items.map { ZoneQuery.SendParcel.ParcelLine(it.playerItemId, it.amount) }, order.gold, order.codPrice,
      order.coachOnly,
    )
    refuseIfNot(zone.ask(accountId, query, idempotencyKey.take(MAX_KEY_LENGTH)).answerOrThrow())
  }

  private fun refuseIfNot(done: ZoneAnswer.PostalDone) {
    val refusal = done.refusal ?: return
    val status = when (refusal) {
      "PARCEL_CANNOT_AFFORD", "PARCEL_CANNOT_PAY" -> HttpStatus.PAYMENT_REQUIRED
      "PARCEL_BAG_FULL" -> HttpStatus.CONFLICT
      else -> HttpStatus.UNPROCESSABLE_ENTITY
    }
    throw ResponseStatusException(status, refusal)
  }

  private companion object {
    const val MAX_KEY_LENGTH = 64
  }
}
