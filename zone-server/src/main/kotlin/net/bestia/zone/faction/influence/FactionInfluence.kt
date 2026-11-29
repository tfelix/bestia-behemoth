package net.bestia.zone.faction.influence

import net.bestia.worldgen.core.Faction
import net.bestia.zone.config.BootCompletion
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.deed.CovenantWeeks
import net.bestia.zone.faction.persistence.DeedTallyRepository
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.EnumMap
import kotlin.math.pow

/**
 * Which Order dominates each province: the one whose deeds there count the most, each past Covenant week's deeds
 * worth [FactionConfig.Influence.weeklyDecay] less. Rebuilt from the deed ledger off the tick, after every deed and
 * once a minute for a new week, so the tick reads it from memory.
 */
@Component
class FactionInfluence(
  private val tallies: DeedTallyRepository,
  private val weeks: CovenantWeeks,
  private val config: FactionConfig,
  private val provinces: ProvinceService,
  private val worldService: WorldService,
  private val boot: BootCompletion,
) {

  @Volatile
  private var dominant: Map<Int, Faction> = emptyMap()

  fun dominantIn(province: Int): Faction? {
    return dominant[province]
  }

  /** The dominant Order of the province around a voxel position. Provinces are laid out in metres. */
  fun dominantAt(x: Long, y: Long): Faction? {
    val voxel = worldService.config.voxelSize
    val province = provinces.provinceAt(x * voxel, y * voxel) ?: return null

    return dominantIn(province.index)
  }

  @Scheduled(fixedDelay = REFRESH_EVERY_MS, initialDelay = FIRST_REFRESH_MS)
  fun refreshScheduled() {
    if (boot.isComplete) {
      refresh()
    }
  }

  fun refresh() {
    val week = weeks.current()
    val influence = HashMap<Int, EnumMap<Faction, Double>>()
    for (tally in tallies.findAll()) {
      val weeksAgo = (week - tally.week).coerceAtLeast(0)
      val weighed = tally.points * config.influence.weeklyDecay.pow(weeksAgo)
      influence.getOrPut(tally.provinceIndex) { EnumMap(Faction::class.java) }.merge(tally.faction, weighed, Double::plus)
    }

    dominant = influence.mapNotNull { (province, byFaction) -> leaderOf(byFaction)?.let { province to it } }.toMap()
  }

  /** The old world's tallies are wiped with it, and the next refresh might not come before the new world's first tick. */
  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    dominant = emptyMap()
  }

  /** Nobody on a tie: a province two Orders hold evenly is contested, not dominated. */
  private fun leaderOf(byFaction: Map<Faction, Double>): Faction? {
    val best = byFaction.maxOf { it.value }
    val leaders = byFaction.filterValues { it == best }.keys

    return leaders.singleOrNull()?.takeIf { best > 0 }
  }

  private companion object {
    const val REFRESH_EVERY_MS = 60_000L
    const val FIRST_REFRESH_MS = 5_000L
  }
}
