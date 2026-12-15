package net.bestia.zone.webclient.query

import net.bestia.bus.contract.ZoneAnswer
import net.bestia.zone.faction.covenant.CovenantProgress
import org.springframework.stereotype.Service

/** The web client's Covenant Watch: the same bars the game's Order window shows. */
@Service
class CovenantQueries(private val progress: CovenantProgress) {

  fun covenant(): ZoneAnswer.CovenantData {
    val week = progress.current()

    return ZoneAnswer.CovenantData(
      week = week.week,
      foothold = week.foothold,
      bars = week.bars.map { ZoneAnswer.CovenantBar(it.faction.name, it.score, it.quota, it.lastWeek?.name, it.advantagePoints) },
      circleOpposes = week.opposedByCircle?.name,
      ascendant = week.globallyAscendant.map { it.name }.sorted(),
    )
  }
}
