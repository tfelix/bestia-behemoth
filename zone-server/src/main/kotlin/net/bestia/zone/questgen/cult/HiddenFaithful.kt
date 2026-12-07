package net.bestia.zone.questgen.cult

import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.core.ThreadKind
import net.bestia.worldgen.pop.PopulationSummary
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import kotlin.math.max

/**
 * The households that still keep a persecuted cult in secret: one in each standing town the cult ever reached. A
 * farming family where the town has one, so the cult's counter never stands in a merchant's way.
 */
@Component
class HiddenFaithful(
  private val worldService: WorldService,
  private val sites: SettlementSiteIndex,
) {

  @Volatile
  private var byCult: Map<Int, Map<Int, Int>>? = null

  /** Household by town, for the cult [cult]; empty for a cult nobody persecutes. */
  fun of(cult: Int): Map<Int, Int> {
    return faithful()[cult].orEmpty()
  }

  /** The cult the household [household] of [town] keeps in secret, if any. */
  fun cultOf(town: Int, household: Int): Int? {
    return faithful().entries.firstOrNull { (_, households) -> households[town] == household }?.key
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    byCult = null
  }

  private fun faithful(): Map<Int, Map<Int, Int>> {
    byCult?.let { return it }

    val chronicle = worldService.generated.world.chronicle
    val seed = worldService.record.seed
    val found = chronicle.threads
      .filter { it.kind == ThreadKind.CULT_PERSECUTED }
      .mapNotNull { thread -> thread.actors.first().takeIf { it.type == ActorType.CULT }?.index }
      .associateWith { cult ->
        chronicle.cults[cult].settlements
          .filter { chronicle.settlementStood(it, chronicle.presentYear) }
          .mapNotNull { town -> sites.siteOf(town)?.population?.let { town to householdOf(it, GenRng.hash(seed, cult.toLong(), town.toLong(), SALT)) } }
          .toMap()
      }

    return found.also { byCult = it }
  }

  /** Businesses take the first households, the farmers the rest, as `Households.one` lays them out. */
  private fun householdOf(town: PopulationSummary, roll: Long): Int {
    val inBusiness = town.businesses.sumOf { (_, count) -> max(1, count) }.coerceAtMost(town.householdCount)
    val farming = town.householdCount - inBusiness

    return if (farming > 0) inBusiness + Math.floorMod(roll, farming) else Math.floorMod(roll, town.householdCount)
  }

  private companion object {
    const val SALT = 0xC017L
  }
}
