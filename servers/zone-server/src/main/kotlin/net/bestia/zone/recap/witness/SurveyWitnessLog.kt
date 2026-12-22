package net.bestia.zone.recap.witness

import net.bestia.zone.cartography.chart.ChartService
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.coverage.CoverageCodec
import net.bestia.zone.cartography.coverage.SurveyGrid
import net.bestia.zone.cartography.survey.SurveyWitness
import net.bestia.zone.ecs.core.World
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.recap.ProvinceCells
import net.bestia.zone.recap.persistence.MasterSurvey
import net.bestia.zone.recap.persistence.MasterSurveyRepository
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component

/** Measures how much ground a survey uncovered that its surveyor had on no chart yet. */
@Component
class SurveyWitnessLog(
  private val surveys: MasterSurveyRepository,
  private val charts: ChartService,
  private val cells: ProvinceCells,
  private val provinces: ProvinceService,
  private val jobs: AsyncJobExecutor,
  private val gameLog: GameLog,
) : SurveyWitness {

  /** Under the master's key, so it runs before the job that hands out the chart of this very survey. */
  override fun surveyed(world: World, ownerMasterId: Long, centreX: Double, centreY: Double, radiusMetres: Double) {
    jobs.submit(ownerMasterId) { measure(ownerMasterId, centreX, centreY, radiusMetres) }
  }

  private fun measure(masterId: Long, centreX: Double, centreY: Double, radiusMetres: Double) {
    val held = charts.inventoryCoverage(masterId)
    val stored = surveys.findByIdOrNull(masterId)
    val own = stored?.coverage?.takeIf { CoverageCodec.isReadableBy(it, held.grid) }?.let { CoverageCodec.decode(it, held.grid) }
      ?: Coverage(held.grid)

    val uncovered = own.unionWith(held).fillDisc(centreX, centreY, radiusMetres)
    val chartedBefore = cells.chartedIn(own)
    own.fillDisc(centreX, centreY, radiusMetres)
    surveys.save(MasterSurvey(masterId, CoverageCodec.encode(own)))

    if (uncovered > 0) {
      val area = uncovered * SurveyGrid.CELL_METRES * SurveyGrid.CELL_METRES
      gameLog.record(GameEvent(GameEventKind.AREA_CHARTED, masterId, amount = area.toLong()))
    }
    for (province in cells.chartedIn(own) - chartedBefore) {
      val name = provinces.provinces.provinces[province].name
      gameLog.record(GameEvent(GameEventKind.PROVINCE_CHARTED, masterId, subject = "$province", detail = name))
    }
  }
}
