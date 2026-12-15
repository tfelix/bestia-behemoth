package net.bestia.zone.faction.deed

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.persistence.DeedTally
import net.bestia.zone.faction.persistence.DeedTallyRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Adds to an Order's tally. Off the tick, one Order at a time, so two deeds never race for a new row. */
@Service
class DeedTallies(private val repository: DeedTallyRepository) {

  @Transactional
  fun add(deed: FactionDeed, faction: Faction, province: Int, week: Int, points: Int) {
    val tally = repository.findByFactionAndDeedAndProvinceIndexAndWeek(faction, deed, province, week)
      ?: DeedTally(faction, deed, province, week)
    tally.points += points
    repository.save(tally)
  }

  /** A razed temple takes the influence it gave its Order in [province] with it. */
  @Transactional
  fun dropTempleDeeds(faction: Faction, province: Int) {
    repository.deleteByFactionAndProvinceIndexAndDeedIn(faction, province, listOf(FactionDeed.TEMPLE_BUILT, FactionDeed.TEMPLE_STANDING))
  }

  /** [add] with [points] times [factor] when another Order earned points in [province] that week. */
  @Transactional
  fun addContested(deed: FactionDeed, faction: Faction, province: Int, week: Int, points: Int, factor: Int) {
    val contested = repository.existsByProvinceIndexAndWeekAndFactionNotAndPointsGreaterThan(province, week, faction, 0)
    add(deed, faction, province, week, if (contested) points * factor else points)
  }
}
