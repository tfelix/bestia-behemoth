package net.bestia.zone.faction.persistence

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.deed.FactionDeed
import org.springframework.data.jpa.repository.JpaRepository

interface DeedTallyRepository : JpaRepository<DeedTally, Long> {

  fun findByWeek(week: Int): List<DeedTally>

  fun deleteByFactionAndProvinceIndexAndDeedIn(faction: Faction, provinceIndex: Int, deeds: Collection<FactionDeed>)

  fun findByDeedAndProvinceIndexAndWeek(deed: FactionDeed, provinceIndex: Int, week: Int): DeedTally?

  fun findByFactionAndDeedAndProvinceIndexAndWeek(faction: Faction, deed: FactionDeed, provinceIndex: Int, week: Int): DeedTally?

  fun existsByProvinceIndexAndWeekAndFactionNotAndPointsGreaterThan(
    provinceIndex: Int,
    week: Int,
    faction: Faction,
    points: Long,
  ): Boolean
}
