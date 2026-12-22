package net.bestia.zone.recap.witness

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.core.WorldWrap
import net.bestia.zone.cartography.chart.ChartService
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.coverage.SurveyGrid
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.recap.ProvinceCells
import net.bestia.zone.recap.persistence.MasterSurvey
import net.bestia.zone.recap.persistence.MasterSurveyRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Optional

class SurveyWitnessLogTest {

  private val grid = SurveyGrid(WorldWrap(WorldConfig(seed = 1L, widthCells = 128, heightCells = 128)))
  private val bought = Coverage(grid)
  private val recorded = mutableListOf<GameEvent>()
  private val stored = HashMap<Long, MasterSurvey>()
  private val surveys = mockk<MasterSurveyRepository> {
    every { findById(any()) } answers { Optional.ofNullable(stored[firstArg()]) }
    every { save(any()) } answers { firstArg<MasterSurvey>().also { stored[MASTER] = it } }
  }
  private val charts = mockk<ChartService> { every { inventoryCoverage(MASTER) } answers { bought.copy() } }
  private val cells = mockk<ProvinceCells> { every { chartedIn(any()) } returns emptySet() }
  private val jobs = mockk<AsyncJobExecutor> { every { submit(any(), any()) } answers { secondArg<() -> Unit>()() } }
  private val gameLog = mockk<GameLog> { every { record(capture(recorded)) } returns Unit }
  private val witness = SurveyWitnessLog(surveys, charts, cells, mockk(), jobs, gameLog)

  private fun survey(x: Double) {
    witness.surveyed(mockk(), MASTER, x, 5_000.0, RADIUS)
  }

  @Test
  fun `ground counts once, however often it is surveyed`() {
    survey(5_000.0)
    survey(5_000.0)

    val disc = Math.PI * RADIUS * RADIUS
    assertEquals(disc, recorded.single().amount.toDouble(), disc * 0.05)
  }

  @Test
  fun `ground on a chart the master already holds is no discovery`() {
    bought.fillDisc(5_000.0, 5_000.0, RADIUS)

    survey(5_000.0)
    assertTrue(recorded.isEmpty())

    survey(5_000.0 + RADIUS)
    assertTrue(recorded.single().amount < Math.PI * RADIUS * RADIUS)
  }

  private companion object {
    const val MASTER = 1L
    const val RADIUS = 1_000.0
  }
}
