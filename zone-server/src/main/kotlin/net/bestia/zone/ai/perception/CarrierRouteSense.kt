package net.bestia.zone.ai.perception

import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.GuildStorageDrops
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
 * Notices a carrier's route: its two chests, or a chest and a steward of the guild, whether a load waits at the
 * start, whether its load fits at the end, and how short the start runs of what it keeps there. A carrier lives at
 * the start of its route. Read from the chests' live contents, which exist whether their props stand in the world.
 */
@Component
class CarrierRouteSense(
  private val structures: PlayerStructureRegistry,
  private val chests: ChestStorages,
  private val care: BagCare,
  private val news: BestiaNews = BestiaNews { },
  private val places: PlaceLookup = PlaceLookup { null },
  private val drops: GuildStorageDrops = GuildStorageDrops.NONE,
) : Sense {

  override val name = "carrierRoute"

  override val intervalSeconds = 2f

  override val reads: ComponentClassSet = setOf(OwnedBestia::class, CarryCapacity::class) + BagCare.READS + drops.reads

  override fun sense(context: SenseContext) {
    val route = context.recall(BestiaDomain.ROUTE) ?: return
    val owned = context.world.get(context.entityId, OwnedBestia::class) ?: return
    val from = chestOf(route.fromPlaceId, owned.masterId)
    val end = from?.let { endOf(context, route, owned, it) }

    if (from == null || end == null || end is End.Refused) {
      forgetRoute(context)
      tellPaused(context, owned, (end as? End.Refused)?.reason ?: NO_ROUTE)
      return
    }
    // The guild is still being looked up: nothing is known about the end yet, and nothing is told.
    if (end is End.Unknown) {
      forgetRoute(context)
      return
    }

    context.remember(BestiaDomain.FROM_CHEST, from)
    when (end) {
      is End.Chest -> context.remember(BestiaDomain.TO_CHEST, end.chest).also { context.forget(BestiaDomain.TO_STEWARD) }
      is End.Guild -> context.remember(BestiaDomain.TO_STEWARD, end.steward).also { context.forget(BestiaDomain.TO_CHEST) }
      else -> Unit
    }
    if (context.recall(BestiaDomain.MAIN_JOB) == BestiaJob.TRANSPORT) {
      context.remember(BestiaDomain.HOME_POSITION, from.position, Blackboard.PERMANENT)
    }

    val bag = context.world.get(context.entityId, Inventory::class) ?: return
    val atFrom = chests.contentsOf(from.structureId)
    val load = care.cargoOf(bag, route.carry).filter { it.itemId != route.keepItemId }
    val waiting = care.cargoOf(atFrom, route.carry).filter { it.itemId != route.keepItemId }
    val loadFits = whatFits(context, end, load)
    val toHasRoom = loadFits.isNotEmpty() || (load.isEmpty() && hasRoomFor(context, end, waiting))
    val worthTheWay = isWorthTheWay(context, route, bag, waiting)
    val kept = route.keepItemId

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

  /** Where the route ends, or why it cannot end there. */
  private sealed interface End {
    data class Chest(val chest: JobChest) : End
    data class Guild(val steward: GuildStorageDrops.Steward) : End
    data class Refused(val reason: String) : End
    data object Unknown : End
  }

  private fun endOf(context: SenseContext, route: TransportRoute, owned: OwnedBestia, from: JobChest): End? {
    if (!route.toGuildStorage) {
      val to = chestOf(route.toPlaceId, owned.masterId) ?: return null
      return End.Chest(to).takeIf { from.position.distance(to.position) <= TransportRoute.MAX_TILES }
    }

    return when (drops.standingOf(context.world, context.entityId)) {
      GuildStorageDrops.Standing.UNKNOWN -> End.Unknown
      GuildStorageDrops.Standing.REFUSED -> End.Refused(GUILD_REFUSED)
      GuildStorageDrops.Standing.ALLOWED -> {
        val steward = drops.stewardNear(context.world, context.entityId, from.position)
        when {
          steward == null -> End.Refused(GUILD_REFUSED)
          from.position.distance(steward.position) > TransportRoute.MAX_TILES -> null
          else -> End.Guild(steward)
        }
      }
    }
  }

  private fun whatFits(context: SenseContext, end: End, goods: List<Inventory.Item>): List<Inventory.Item> {
    return when (end) {
      is End.Chest -> ChestStorage.whatFits(chests.contentsOf(end.chest.structureId), goods)
      is End.Guild -> drops.whatFits(context.world, context.entityId, goods)
      else -> emptyList()
    }
  }

  /** A chest with a free slot takes something; the guild storage is asked about what actually waits. */
  private fun hasRoomFor(context: SenseContext, end: End, waiting: List<Inventory.Item>): Boolean {
    return when (end) {
      is End.Chest -> chests.contentsOf(end.chest.structureId).size() < ChestStorage.SLOTS
      is End.Guild -> whatFits(context, end, waiting).isNotEmpty()
      else -> false
    }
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
      BestiaDomain.FROM_CHEST, BestiaDomain.TO_CHEST, BestiaDomain.TO_STEWARD, BestiaDomain.CARGO_IN_BAG, BestiaDomain.TO_HAS_ROOM,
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
    const val GUILD_REFUSED = "GUILD_REFUSED"
  }
}
