package net.bestia.zone.faction.covenant

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.persistence.CovenantWeekRecord
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import net.bestia.zone.honor.CircleReading
import net.bestia.zone.world.WorldRecreatedEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * What last week's Covenant decides for this week: whom the Circle opposes (the Reading) and which Orders carry
 * their Ascendancy everywhere. Held in memory for the tick, refreshed by [CovenantJob].
 */
@Component
class CovenantStanding(
  private val records: CovenantWeekRepository,
) : CircleReading {

  private class Standing(val opposedByCircle: Faction?, val globallyAscendant: Set<Faction>)

  @Volatile
  private var standing = Standing(null, emptySet())

  override fun opposedByCircle(): Faction? {
    return standing.opposedByCircle
  }

  fun isGloballyAscendant(faction: Faction): Boolean {
    return faction in standing.globallyAscendant
  }

  /** Only last week counts: a week the server slept through decides nothing for this one. */
  fun refresh(currentWeek: Int) {
    val lastWeek = records.findByWeek(currentWeek - 1)
    standing = Standing(readingOf(lastWeek), ascendantIn(lastWeek))
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    standing = Standing(null, emptySet())
  }

  /** The Circle opposes whichever of Chaos and Eternity got further toward its quota. */
  private fun readingOf(week: List<CovenantWeekRecord>): Faction? {
    val chaos = week.firstOrNull { it.faction == Faction.CHAOS }?.share ?: 0.0
    val eternity = week.firstOrNull { it.faction == Faction.ETERNITY }?.share ?: 0.0

    return when {
      chaos > eternity -> Faction.CHAOS
      eternity > chaos -> Faction.ETERNITY
      else -> null
    }
  }

  private fun ascendantIn(week: List<CovenantWeekRecord>): Set<Faction> {
    return week.filter { it.result == CovenantResult.MET || it.result == CovenantResult.EXCEEDED }.map { it.faction }.toSet()
  }
}
