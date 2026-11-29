package net.bestia.zone.ai.perception

import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.JobChest
import net.bestia.zone.ai.domain.bestia.NamedPlace
import net.bestia.zone.ai.domain.bestia.PlaceLookup
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.ai.profile.TransportRoute
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.bestia.diary.BestiaNews
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.care.BagCare
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.ChestStorage
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.chest.ChestStorages
import org.springframework.stereotype.Component

/**
 * Notices a carrier's route: its two chests, whether a load waits at the start, whether its load fits at the end,
 * and how short the start runs of what it keeps there. A carrier lives at the start of its route.
 * Read from the chests' live contents, which exist whether their props stand in the world or not.
 */
@Component
class CarrierRouteSense(
  private val structures: PlayerStructureRegistry,
  private val chests: ChestStorages,
  private val care: BagCare,
  private val news: BestiaNews = BestiaNews { },
  private val places: PlaceLookup = PlaceLookup { null },
) : Sense {

  override val name = "carrierRoute"

  override val intervalSeconds = 2f

  override val reads: ComponentClassSet = setOf(OwnedBestia::class, CarryCapacity::class) + BagCare.READS

  override fun sense(context: SenseContext) {
    val route = context.recall(BestiaDomain.ROUTE) ?: return
    val owned = context.world.get(context.entityId, OwnedBestia::class) ?: return
    val from = chestOf(route.fromPlaceId, owned.masterId)
    val to = chestOf(route.toPlaceId, owned.masterId)

    if (from == null || to == null || from.position.distance(to.position) > TransportRoute.MAX_TILES) {
      forgetRoute(context)
      tellPaused(context, owned, NO_ROUTE)
      return
    }

    context.remember(BestiaDomain.FROM_CHEST, from)
    context.remember(BestiaDomain.TO_CHEST, to)
    if (context.recall(BestiaDomain.MAIN_JOB) == BestiaJob.TRANSPORT) {
      context.remember(BestiaDomain.HOME_POSITION, from.position, Blackboard.PERMANENT)
    }

    val bag = context.world.get(context.entityId, Inventory::class) ?: return
    val atFrom = chests.contentsOf(from.structureId)
    val atTo = chests.contentsOf(to.structureId)
    val load = care.cargoOf(bag, route.carry).filter { it.itemId != route.keepItemId }
    val loadFits = ChestStorage.whatFits(atTo, load)
    val waiting = care.cargoOf(atFrom, route.carry).filter { it.itemId != route.keepItemId }
    val kept = route.keepItemId
    val toHasRoom = atTo.size() < ChestStorage.SLOTS || loadFits.isNotEmpty()
    val worthTheWay = isWorthTheWay(context, route, bag, waiting)

    context.remember(BestiaDomain.CARGO_IN_BAG, load.isNotEmpty())
    context.remember(BestiaDomain.TO_HAS_ROOM, toHasRoom)
    context.remember(BestiaDomain.LOAD_WAITING, worthTheWay)
    val keepShort = (route.keepAmount - (kept?.let { countOf(atFrom, it) } ?: 0)).coerceAtLeast(0)
    context.remember(BestiaDomain.KEEP_SHORT, keepShort)
    context.remember(BestiaDomain.KEEP_IN_BAG, keepShort > 0 && bag.getItems().any { it.itemId == kept && !it.equipped })

    // Stuck with a load the end takes none of, or with a load waiting for an end that is full.
    val toFull = if (load.isNotEmpty()) loadFits.isEmpty() else worthTheWay && !toHasRoom
    tellPaused(context, owned, TO_FULL.takeIf { toFull })
  }

  /** Anything waits, or as much as it can carry, as the route says. */
  private fun isWorthTheWay(context: SenseContext, route: TransportRoute, bag: Inventory, waiting: List<Inventory.Item>): Boolean {
    if (waiting.isEmpty()) return false
    if (route.leaveWhen == TransportRoute.LeaveWhen.ANY) return true
    val capacity = context.world.get(context.entityId, CarryCapacity::class) ?: return true

    return waiting.sumOf { it.totalWeight } >= capacity.max - bag.totalWeight
  }

  private fun countOf(contents: Inventory, itemId: Long): Int {
    return contents.getItems().filter { it.itemId == itemId }.sumOf { it.amount }
  }

  /** A chest place of the master's whose chest still stands. */
  private fun chestOf(placeId: Long?, masterId: Long): JobChest? {
    val place = placeId?.let(places::placeOf)?.takeIf { it.kind == NamedPlace.Kind.CHEST && it.masterId == masterId } ?: return null
    val chest = place.chestStructureId?.let(structures::of)
      ?.takeIf { it.ownerMasterId == masterId && !it.isUnderConstruction }
      ?: return null

    return JobChest(chest.id, chest.position, place.name)
  }

  private fun forgetRoute(context: SenseContext) {
    listOf(
      BestiaDomain.FROM_CHEST, BestiaDomain.TO_CHEST, BestiaDomain.CARGO_IN_BAG, BestiaDomain.TO_HAS_ROOM,
      BestiaDomain.LOAD_WAITING, BestiaDomain.KEEP_IN_BAG, BestiaDomain.KEEP_SHORT,
    ).forEach(context::forget)
  }

  /** Once per stretch of being stopped, and once more for a new reason. */
  private fun tellPaused(context: SenseContext, owned: OwnedBestia, reason: String?) {
    if (context.recall(BestiaDomain.ROUTE_PAUSE_TOLD) == reason) return

    if (reason == null) {
      context.forget(BestiaDomain.ROUTE_PAUSE_TOLD)
      return
    }
    context.remember(BestiaDomain.ROUTE_PAUSE_TOLD, reason)
    news.tell(BestiaHappened(this, owned.masterId, owned.playerBestiaId, BestiaHappened.Kind.WORK_PAUSED, reason = reason))
  }

  private companion object {
    /** Why a carrier stopped, in its diary. */
    const val NO_ROUTE = "NO_ROUTE"
    const val TO_FULL = "TO_FULL"
  }
}
