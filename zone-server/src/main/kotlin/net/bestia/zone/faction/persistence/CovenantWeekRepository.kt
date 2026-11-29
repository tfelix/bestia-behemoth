package net.bestia.zone.faction.persistence

import net.bestia.worldgen.core.Faction
import org.springframework.data.jpa.repository.JpaRepository

interface CovenantWeekRepository : JpaRepository<CovenantWeekRecord, Long> {

  fun findTopByOrderByWeekDesc(): CovenantWeekRecord?

  fun findByWeek(week: Int): List<CovenantWeekRecord>

  /** Oldest first. */
  fun findByFactionAndWeekLessThanOrderByWeek(faction: Faction, week: Int): List<CovenantWeekRecord>
}
