package net.bestia.zone.faction.deed

import net.bestia.zone.faction.persistence.DeedTally
import net.bestia.zone.faction.persistence.DeedTallyRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Adds to an Order's tally. Off the tick, one Order at a time, so two deeds never race for a new row. */
@Service
class DeedTallies(private val repository: DeedTallyRepository) {

  @Transactional
  fun add(deed: FactionDeed, province: Int, week: Int, points: Int) {
    val tally = repository.findByDeedAndProvinceIndexAndWeek(deed, province, week)
      ?: DeedTally(deed.faction, deed, province, week)
    tally.points += points
    repository.save(tally)
  }

  /** [add] with [points] times [factor] when another Order earned points in [province] that week. */
  @Transactional
  fun addContested(deed: FactionDeed, province: Int, week: Int, points: Int, factor: Int) {
    val contested = repository.existsByProvinceIndexAndWeekAndFactionNotAndPointsGreaterThan(province, week, deed.faction, 0)
    add(deed, province, week, if (contested) points * factor else points)
  }
}
