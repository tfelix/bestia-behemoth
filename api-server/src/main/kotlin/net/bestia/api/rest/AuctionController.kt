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
 * The auction house through one of the master's bestias that stands at one: the app acts as that bestia, from its
 * own bag, under the house's own rules. Not cached: listings change with every sale.
 */
@RestController
@RequestMapping("/v1/web-client/masters/{masterId}/auction")
class AuctionController(private val zone: ZoneClient) {

  data class AuctionWorker(val playerBestiaId: Long, val name: String, val houseName: String)

  data class AuctionBid(val current: Long, val nextMin: Long, val buyout: Long, val leading: Boolean)

  /** [bid] is null for a fixed price. */
  data class AuctionListing(
    val listingId: Long,
    val item: String,
    val amount: Int,
    val itemLevel: Int,
    val price: Long,
    val sellerName: String,
    val townName: String,
    val expiresAtEpochMs: Long,
    val bid: AuctionBid?,
  )

  /** Everything but [workers] stays empty until a standing bestia is asked for. [till] is set for the house's owner. */
  data class AuctionHouseView(
    val workers: List<AuctionWorker>,
    val houseName: String?,
    val till: Long?,
    val page: Int,
    val pageCount: Int,
    val listings: List<AuctionListing>,
    val bag: List<ParcelController.BagLine>,
  )

  /** [action] is LIST, BUY, BID, CANCEL or TILL; [price] is the bid for BID. */
  data class AuctionOrder(
    val playerBestiaId: Long,
    val action: String,
    val listingId: Long = 0,
    val playerItemId: Long = 0,
    val amount: Int = 0,
    val price: Long = 0,
    val days: Int = 0,
    val buyout: Long? = null,
  )

  @GetMapping
  fun view(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @RequestParam(required = false) bestiaId: Long?,
    @RequestParam(defaultValue = "false") mine: Boolean,
    @RequestParam(defaultValue = "0") page: Int,
    @RequestParam(required = false) item: String?,
  ): AuctionHouseView {
    val answer = zone.ask(accountId, ZoneQuery.AuctionHouse(masterId, bestiaId, mine, page, item))
      .answerOrThrow<ZoneAnswer.AuctionHouse>()

    return AuctionHouseView(
      answer.workers.map { AuctionWorker(it.playerBestiaId, it.name, it.houseName) },
      answer.houseName,
      answer.till,
      answer.page,
      answer.pageCount,
      answer.listings.map { listing ->
        AuctionListing(
          listing.listingId, listing.item, listing.amount, listing.itemLevel, listing.price, listing.sellerName,
          listing.townName, listing.expiresAtEpochMs,
          listing.bid?.let { AuctionBid(it.current, it.nextMin, it.buyout, it.leading) },
        )
      },
      answer.bag.map { ParcelController.BagLine(it.playerItemId, it.item, it.amount) },
    )
  }

  /** 402: the bestia's bag cannot pay. 409: the listing is gone. 422: anything else, by the game's reason. */
  @PostMapping("/act")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  fun act(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @PathVariable masterId: Long,
    @RequestHeader("Idempotency-Key") idempotencyKey: String,
    @RequestBody order: AuctionOrder,
  ) {
    val query = ZoneQuery.AuctionAct(
      masterId, order.playerBestiaId, order.action, order.listingId, order.playerItemId, order.amount, order.price,
      order.days, order.buyout,
    )
    val refusal = zone.ask(accountId, query, idempotencyKey.take(MAX_KEY_LENGTH)).answerOrThrow<ZoneAnswer.AuctionDone>().refusal
      ?: return
    val status = when (refusal) {
      "AUCTION_CANNOT_AFFORD", "AUCTION_CANNOT_AFFORD_FEE" -> HttpStatus.PAYMENT_REQUIRED
      "AUCTION_LISTING_GONE" -> HttpStatus.CONFLICT
      else -> HttpStatus.UNPROCESSABLE_ENTITY
    }
    throw ResponseStatusException(status, refusal)
  }

  private companion object {
    const val MAX_KEY_LENGTH = 64
  }
}
