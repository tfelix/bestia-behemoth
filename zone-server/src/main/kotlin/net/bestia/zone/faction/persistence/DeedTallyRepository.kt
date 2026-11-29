package net.bestia.zone.faction.persistence

import net.bestia.zone.faction.deed.FactionDeed
import org.springframework.data.jpa.repository.JpaRepository

interface DeedTallyRepository : JpaRepository<DeedTally, Long> {

  fun findByDeedAndProvinceIndexAndWeek(deed: FactionDeed, provinceIndex: Int, week: Int): DeedTally?
}
