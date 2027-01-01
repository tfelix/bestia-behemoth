package net.bestia.zone.pantheon

import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.ecs.core.World
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.meal.MealCatalog
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.prop.device.DeviceBag
import net.bestia.zone.util.EntityId
import net.bestia.zone.worldevent.contract.ContributionLedger
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.DayPart
import org.springframework.stereotype.Service

/**
 * What a master lays before a town's god, one piece at a time. During the god's feast it scores in the offering
 * contest; on an ordinary day food laid down at dusk keeps the town's custom. Tick thread only.
 */
@Service
class TempleOfferings(
  private val patrons: TownPatrons,
  private val calendar: FeastCalendar,
  private val clock: BestiaClock,
  private val honor: HonorService,
  private val ledger: ContributionLedger,
  private val bag: DeviceBag,
  private val items: ItemTemplateRegistry,
  private val meals: MealCatalog,
  private val commodities: CommodityItems,
) {

  sealed interface Outcome {
    /** Scored [points] in the contest of the feast running. */
    data class Scored(val points: Long, val favoured: Boolean) : Outcome
    data object KeptCustom : Outcome
    data object Accepted : Outcome
    data object NotHeld : Outcome
    data object NoGod : Outcome
  }

  /** Days are kept one at a time, as `PatronBlessings` keeps them. */
  private var day = -1L
  private val keptToday = HashSet<Pair<Long, Int>>()

  /** The item ids [holder] could offer, each once, in bag order. */
  fun offerable(world: World, holder: EntityId): List<Long> {
    val coin = commodities.coinItemId()
    return world.get(holder, Inventory::class)?.getItems().orEmpty()
      .filter { it.isStackable && it.itemId != coin && kindOf(it.itemId) != null && !items.isBound(it.itemId) }
      .map { it.itemId }
      .distinct()
  }

  /** What the offering earns is credited once the database took the item, too. */
  fun offer(world: World, master: EntityId, settlement: Int, itemId: Long): Outcome {
    val patron = patrons.of(settlement) ?: return Outcome.NoGod
    val masterInfo = world.get(master, Master::class) ?: return Outcome.NoGod
    val kind = kindOf(itemId) ?: return Outcome.NotHeld
    if (itemId !in offerable(world, master)) return Outcome.NotHeld

    val now = clock.now()
    val today = now.absoluteDay.toLong()
    val feast = calendar.feastOn(settlement, today)
    if (feast?.kind == FeastKind.PATRON) {
      val favoured = kind == DomainCustoms.of(patron.domain).favoured
      val points = worthOf(itemId) * if (favoured) FAVOURED_FACTOR else 1
      val contest = contestKey(settlement, feast.startDay)
      val isTaken = bag.take(world, master, itemId, 1, whenPaid = {
        ledger.add(contest, masterInfo.masterId, masterInfo.name, AXIS, points.toDouble())
      })
      return if (isTaken) Outcome.Scored(points, favoured) else Outcome.NotHeld
    }

    val custom = masterInfo.masterId to settlement
    val keepsCustom = kind == OfferingKind.FOOD && now.dayPart == DayPart.DUSK && custom !in keptOn(today)
    val isTaken = bag.take(world, master, itemId, 1, whenPaid = {
      if (keepsCustom) honor.recordWith(this, HonorAct.KEEP_CUSTOM, master, settlement)
    })
    if (!isTaken) return Outcome.NotHeld
    if (!keepsCustom) return Outcome.Accepted
    keptToday.add(custom)

    return Outcome.KeptCustom
  }

  private fun keptOn(today: Long): Set<Pair<Long, Int>> {
    if (today != day) {
      day = today
      keptToday.clear()
    }

    return keptToday
  }

  /** Null for what no god takes: gear, which does not stack, is filtered before this. */
  fun kindOf(itemId: Long): OfferingKind? {
    val template = items.templateOf(itemId) ?: return null
    val eaten = commodities.commodityOf(itemId)?.let { it.perCapitaPerDay > 0.0 } == true

    return when {
      meals.isMeal(itemId) || eaten -> OfferingKind.FOOD
      template.type == Item.ItemType.AMMO -> OfferingKind.AMMO
      template.type == Item.ItemType.USABLE -> OfferingKind.REMEDY
      template.type == Item.ItemType.ETC -> OfferingKind.MATERIAL
      else -> null
    }
  }

  /** A traded good is worth its reference price; anything else its item level, as no market prices it. */
  fun worthOf(itemId: Long): Long {
    commodities.commodityOf(itemId)?.let { return Math.round(it.refPrice).coerceAtLeast(1) }

    return (items.baseLevelOf(itemId) ?: 1).toLong() * WORTH_PER_LEVEL
  }

  companion object {
    const val CONTEST_EVENT = "feast-contest"
    val AXIS = ContributionLedger.Axis.WORK

    const val FAVOURED_FACTOR = 2L
    const val WORTH_PER_LEVEL = 10L

    /** One key per town and feast, so a contest outlives a restart through the ledger's journal. */
    fun contestKey(settlement: Int, startDay: Long): ContributionLedger.Key {
      return ContributionLedger.Key(CONTEST_EVENT, (settlement.toLong() shl 32) or (startDay and 0xFFFF_FFFFL))
    }

    fun settlementOf(key: ContributionLedger.Key): Int {
      return (key.subjectId ushr 32).toInt()
    }

    fun startDayOf(key: ContributionLedger.Key): Long {
      return key.subjectId and 0xFFFF_FFFFL
    }
  }
}
