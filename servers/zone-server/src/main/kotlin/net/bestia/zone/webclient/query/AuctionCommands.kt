package net.bestia.zone.webclient.query

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.BusReply.Status
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.auction.AuctionHouses
import net.bestia.zone.auction.AuctionListingsSMSG
import net.bestia.zone.auction.AuctionQuery
import net.bestia.zone.auction.AuctionService
import net.bestia.zone.auction.ListingTerms
import net.bestia.zone.auction.PlayerHouseService
import net.bestia.zone.blackboard.BestiaEntities
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.SMSG
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.stereotype.Service

/**
 * The auction house from the web client, through one of the master's bestias that stands at one: the app acts as
 * that bestia would at the house, from its own bag, under the house's own rules. Writes run in the account's inbox.
 */
@Service
class AuctionCommands(
  private val owned: OwnedMasters,
  private val auctions: AuctionService,
  private val playerHouses: PlayerHouseService,
  private val houses: AuctionHouses,
  private val bestias: BestiaEntities,
  private val templates: ItemTemplateRegistry,
  private val aoi: EntityAOIService,
  private val world: WorldView,
  private val inbox: AccountTaskExecutor,
) {

  /** A bestia at a house, as the app asked for it. */
  private data class AtHouse(val entityId: EntityId, val houseEntityId: EntityId, val at: AuctionHouses.At)

  fun house(correlationId: String, accountId: Long, query: ZoneQuery.AuctionHouse): BusReply {
    owned.find(accountId, query.masterId) ?: return BusReply.of(correlationId, Status.NOT_FOUND)
    val workers = workersOf(query.masterId)
    val bestiaId = query.playerBestiaId ?: return BusReply.ok(correlationId, ZoneAnswer.AuctionHouse(workers))
    val at = atHouse(query.masterId, bestiaId) ?: return BusReply.ok(correlationId, ZoneAnswer.AuctionHouse(workers))

    val answers = mutableListOf<SMSG>()
    val itemIds = query.item?.let { templates.idOf(it) }?.let(::listOf).orEmpty()
    auctions.search(visitOf(accountId, query.masterId, bestiaId, at, answers::add), AuctionQuery(at.houseEntityId, null, 0, 0, itemIds, query.mine, query.page))
    val page = answers.filterIsInstance<AuctionListingsSMSG>().firstOrNull()
    val owned = (at.at as? AuctionHouses.At.Player)?.takeIf { it.house.ownerMasterId == query.masterId }

    return BusReply.ok(
      correlationId,
      ZoneAnswer.AuctionHouse(
        workers = workers,
        houseName = at.at.townName,
        till = owned?.let(playerHouses::tillOf),
        page = page?.page ?: 0,
        pageCount = page?.pageCount ?: 0,
        listings = page?.listings.orEmpty().map(::listingOf),
        bag = bagOf(at.entityId),
      ),
    )
  }

  fun act(correlationId: String, accountId: Long, query: ZoneQuery.AuctionAct): BusReply {
    var reply = BusReply.of(correlationId, Status.NOT_FOUND)
    inbox.onIo(accountId) {
      // Never let this throw: a failure in an account's inbox closes that account's game connection.
      reply = try {
        owned.find(accountId, query.masterId) ?: return@onIo
        val at = atHouse(query.masterId, query.playerBestiaId)
        BusReply.ok(correlationId, ZoneAnswer.AuctionDone(if (at == null) NOT_AT_A_HOUSE else perform(accountId, query, at)?.name))
      } catch (e: Exception) {
        LOG.error(e) { "Auction request of master ${query.masterId} of account $accountId failed" }
        BusReply.of(correlationId, Status.BUSY, "internal error")
      }
    }.join()

    return reply
  }

  /** @return the first refusal the house gave, or null */
  private fun perform(accountId: Long, query: ZoneQuery.AuctionAct, at: AtHouse): OpError? {
    val refusals = mutableListOf<OpError>()
    val visit = visitOf(accountId, query.masterId, query.playerBestiaId, at) { answer ->
      if (answer is OperationErrorSMSG) refusals += answer.code
    }

    when (query.action) {
      "LIST" -> auctions.list(visit, query.playerItemId, query.amount, ListingTerms(query.price, query.days, query.buyout))
      "BUY" -> auctions.buy(visit, query.listingId)
      "BID" -> auctions.bid(visit, query.listingId, query.price)
      "CANCEL" -> auctions.takeDown(visit, query.listingId)
      "TILL" -> {
        val house = (at.at as? AuctionHouses.At.Player)?.takeIf { it.house.ownerMasterId == query.masterId }
          ?: return OpError.REQUEST_REFUSED
        playerHouses.emptyTill(house, at.entityId, query.playerBestiaId)?.let(refusals::add)
      }
      else -> return OpError.REQUEST_REFUSED
    }

    return refusals.firstOrNull()
  }

  private fun visitOf(
    accountId: Long, masterId: Long, bestiaId: Long, at: AtHouse, send: (SMSG) -> Unit,
  ): AuctionService.Visit {
    return AuctionService.Visit(accountId, AuctionService.Actor(masterId, bestiaId, at.entityId), at.houseEntityId, send)
  }

  private fun atHouse(masterId: Long, bestiaId: Long): AtHouse? {
    val entityId = bestias.liveEntityOf(bestiaId) ?: return null

    return world.read {
      get(entityId, OwnedBestia::class)?.takeIf { it.masterId == masterId } ?: return@read null
      houseNear(this, entityId)?.let { (houseId, at) -> AtHouse(entityId, houseId, at) }
    }
  }

  private fun houseNear(world: World, entityId: EntityId): Pair<EntityId, AuctionHouses.At>? {
    val at = world.get(entityId, Position::class)?.toVec3L() ?: return null

    return aoi.queryEntitiesInCube(at, SEARCH_TILES).asSequence()
      .filter { world.get(it, StaticVisual::class)?.kind == StaticEntityKind.AUCTION_HOUSE }
      .mapNotNull { houseId -> houses.houseInReach(world, entityId, houseId)?.let { houseId to it } }
      .firstOrNull()
  }

  /** The master's bestias that stand at an auction house now. */
  private fun workersOf(masterId: Long): List<ZoneAnswer.AuctionHouse.Worker> {
    val townOfBestia = world.read {
      val found = LinkedHashMap<PlayerBestiaId, String>()
      query(OwnedBestia::class).each { id ->
        val bestia = get<OwnedBestia>()
        if (bestia.masterId != masterId) return@each
        val house = houseNear(this@read, id)?.second ?: return@each
        found[bestia.playerBestiaId] = house.townName
      }
      found
    }

    // After the read: a name comes from the database, and the tick waits as long as this thread holds the world.
    return townOfBestia.map { (bestiaId, town) -> ZoneAnswer.AuctionHouse.Worker(bestiaId, bestias.nameOf(bestiaId), town) }
  }

  private fun listingOf(row: AuctionListingsSMSG.Row): ZoneAnswer.AuctionHouse.Listing {
    return ZoneAnswer.AuctionHouse.Listing(
      listingId = row.listingId,
      item = templates.identifierOf(row.goods.itemId).orEmpty(),
      amount = row.goods.amount,
      itemLevel = row.goods.itemLevel,
      price = row.price,
      sellerName = row.sellerName,
      townName = row.townName,
      expiresAtEpochMs = row.expiresAt.toEpochMilli(),
      bid = row.bid?.let { ZoneAnswer.AuctionHouse.Bid(it.current, it.nextMin, it.buyout, it.leading) },
    )
  }

  private fun bagOf(entityId: EntityId): List<ZoneAnswer.Parcels.BagLine> {
    return world.read {
      get(entityId, Inventory::class)?.getItems().orEmpty()
        .filter { !it.equipped }
        .map { ZoneAnswer.Parcels.BagLine(it.playerItemId, templates.identifierOf(it.itemId).orEmpty(), it.amount) }
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    /** Not an OpError: the app knows it before asking the game anything. */
    const val NOT_AT_A_HOUSE = "BESTIA_NOT_AT_AN_AUCTION_HOUSE"

    /** Wide enough to hold the footprint of the largest market hall. */
    const val SEARCH_TILES = 40L
  }
}
