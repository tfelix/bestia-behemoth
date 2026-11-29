package net.bestia.zone.faction.covenant

import net.bestia.zone.faction.persistence.CovenantWeekRepository
import net.bestia.zone.faction.persistence.WeekMemberRepository
import net.bestia.zone.world.WorldScopedData
import org.springframework.stereotype.Component

/** The Covenant scores one world. */
@Component
class CovenantWipe(
  private val records: CovenantWeekRepository,
  private val members: WeekMemberRepository,
) : WorldScopedData {

  override fun wipe() {
    records.deleteAllInBatch()
    members.deleteAllInBatch()
  }
}
