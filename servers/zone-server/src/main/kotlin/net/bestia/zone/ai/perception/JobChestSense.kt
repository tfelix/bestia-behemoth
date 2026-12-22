package net.bestia.zone.ai.perception

import net.bestia.zone.ai.domain.bestia.PlaceLookup
import net.bestia.zone.bestia.diary.BestiaNews
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.JobChest
import net.bestia.zone.ai.domain.bestia.NamedPlace
import net.bestia.zone.ai.domain.bestia.WorkStop
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.care.BagCare
import net.bestia.zone.item.care.CareItems
import net.bestia.zone.item.ecs.ChestStorage
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.chest.ChestStorages
import net.bestia.zone.prop.station.WorkAssignment
import org.springframework.stereotype.Component

/**
 * Notices a gatherer's or crafter's job chest, its master's chest nearest the area, or nearest the station it works:
 * whether what it carries still fits there, and whether there is food in it.
 * Read from the chest's live contents, which exist whether its prop stands in the world or not.
 */
@Component
class JobChestSense(
  private val structures: PlayerStructureRegistry,
  private val chests: ChestStorages,
  private val care: BagCare,
  private val news: BestiaNews = BestiaNews { },
  private val places: PlaceLookup = PlaceLookup { null },
) : Sense {

  override val name = "jobChest"

  override val intervalSeconds = 2f

  override val reads: ComponentClassSet = setOf(OwnedBestia::class, WorkAssignment::class) + BagCare.READS

  override fun sense(context: SenseContext) {
    val area = context.recall(BestiaDomain.GATHER_AREA)
      ?: context.recall(BestiaDomain.CRAFT_AREA)
      ?: context.recall(BestiaDomain.MINE_AREA)
      ?: context.recall(BestiaDomain.BUILD_AREA)
      ?: context.recall(BestiaDomain.TEND_AREA)
      ?: return
    val masterId = context.world.get(context.entityId, OwnedBestia::class)?.masterId ?: return
    // At a station, the chest nearest it is the one that pays its queue.
    val workplace = context.world.get(context.entityId, WorkAssignment::class)?.position
    val named = namedChest(context, masterId)
    val chest = named ?: nearestChest(masterId, workplace ?: area.center)
    val items = context.recall(BestiaDomain.CARE_ITEMS) ?: CareItems()
    val goods = context.world.get(context.entityId, Inventory::class)?.let { care.spareGoods(it, items) }.orEmpty()

    if (chest == null) {
      val gathers = context.recall(BestiaDomain.GATHER_AREA) != null
      val bagFull = goods.isNotEmpty() && BestiaDomain.bagFull(context.agent.memory.snapshot())
      tellWhenStopped(context, WorkStop.NO_CHEST.takeIf { gathers && bagFull })

      context.remember(BestiaDomain.NO_CHEST_NEAR, true)
      context.forget(BestiaDomain.JOB_CHEST)
      context.forget(BestiaDomain.CHEST_HAS_ROOM)
      context.forget(BestiaDomain.GOODS_TO_HAUL)
      context.forget(BestiaDomain.FOOD_IN_CHEST)
      context.forget(BestiaDomain.FOOD_STOCK_IN_CHEST)
      return
    }

    val contents = chests.contentsOf(chest.id)
    val goodsThatFit = ChestStorage.whatFits(contents, goods)

    tellWhenStopped(context, WorkStop.CHEST_FULL.takeIf { goods.isNotEmpty() && goodsThatFit.isEmpty() })

    context.forget(BestiaDomain.NO_CHEST_NEAR)
    context.remember(BestiaDomain.JOB_CHEST, JobChest(chest.id, chest.position, named?.let { chestPlaceOf(context)?.name }))
    context.remember(BestiaDomain.CHEST_HAS_ROOM, contents.size() < ChestStorage.SLOTS || goodsThatFit.isNotEmpty())
    context.remember(BestiaDomain.GOODS_TO_HAUL, goodsThatFit.isNotEmpty())
    context.remember(BestiaDomain.FOOD_IN_CHEST, care.hasFor(contents, BagCare.Need.STAMINA, items))
    context.remember(BestiaDomain.FOOD_STOCK_IN_CHEST, care.staminaStockOf(contents, items))
  }

  /** Once per stop: until its master acts, a bestia that can put nothing more away does no work. */
  private fun tellWhenStopped(context: SenseContext, stop: WorkStop?) {
    if (stop == context.recall(BestiaDomain.STOPPED_FOR)) return
    if (stop == null) {
      context.forget(BestiaDomain.STOPPED_FOR)
      return
    }

    context.remember(BestiaDomain.STOPPED_FOR, stop)
    val owned = context.world.get(context.entityId, OwnedBestia::class) ?: return
    news.tell(
      BestiaHappened(this, owned.masterId, owned.playerBestiaId, BestiaHappened.Kind.WORK_PAUSED, reason = stop.name)
    )
  }

  /** The chest the orders name, while it stands and is still the master's. */
  private fun namedChest(context: SenseContext, masterId: Long): StructureEntry? {
    val structureId = chestPlaceOf(context)?.chestStructureId ?: return null

    return structures.of(structureId)?.takeIf { it.ownerMasterId == masterId && !it.isUnderConstruction }
  }

  private fun chestPlaceOf(context: SenseContext): NamedPlace? {
    return context.recall(BestiaDomain.CHEST_PLACE_ID)?.let(places::placeOf)
  }

  private fun nearestChest(masterId: Long, to: Vec3L): StructureEntry? {
    return structures.all()
      .filter { it.kind == StaticEntityKind.CHEST && it.ownerMasterId == masterId && !it.isUnderConstruction }
      .filter { it.position.distance(to) <= MAX_CHEST_DISTANCE }
      .minByOrNull { it.position.distance(to) }
  }

  private companion object {
    /**
     * Tiles from the area's centre or the station. Far enough for a camp beside a wood, near enough that hauling is
     * not a trek.
     */
    const val MAX_CHEST_DISTANCE = 64L
  }
}
