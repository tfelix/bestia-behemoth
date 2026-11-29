package net.bestia.zone.faction.covenant

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.persistence.WeekMember
import net.bestia.zone.faction.persistence.WeekMemberRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Notes who did a deed for its Order in a week. Off the tick, one Order at a time, like the tallies. */
@Service
class CovenantAttendance(private val members: WeekMemberRepository) {

  @Transactional
  fun attend(week: Int, faction: Faction, masterId: Long) {
    if (!members.existsByWeekAndMasterId(week, masterId)) {
      members.save(WeekMember(week, faction, masterId))
    }
  }
}
