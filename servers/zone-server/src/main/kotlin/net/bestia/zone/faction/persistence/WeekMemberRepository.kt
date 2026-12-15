package net.bestia.zone.faction.persistence

import net.bestia.worldgen.core.Faction
import org.springframework.data.jpa.repository.JpaRepository

interface WeekMemberRepository : JpaRepository<WeekMember, Long> {

  fun existsByWeekAndMasterId(week: Int, masterId: Long): Boolean

  fun countByWeekAndFaction(week: Int, faction: Faction): Long
}
