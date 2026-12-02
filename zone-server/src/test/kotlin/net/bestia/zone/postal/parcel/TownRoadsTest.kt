package net.bestia.zone.postal.parcel

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.zone.navigation.graph.MacroGraphService
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.postal.persistence.TownRoad
import net.bestia.zone.postal.persistence.TownRoadRepository
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class TownRoadsTest {

  private val rows = ArrayList<TownRoad>()
  private val repository = mockk<TownRoadRepository> {
    val saved = slot<TownRoad>()
    every { save(capture(saved)) } answers { saved.captured.also { if (it !in rows) rows += it } }
    every { findByFromSettlementAndToSettlement(any(), any()) } answers {
      rows.firstOrNull { it.fromSettlement == firstArg() && it.toSettlement == secondArg() }
    }
  }
  private val roads = mockk<RoadDistance> { every { road(1, 2) } returns RoadDistance.Road(3.0, listOf(5, 6)) }
  private val edgeChanged = slot<(Int) -> Unit>()
  private val macroGraph = mockk<MacroGraphService> { every { onEdgeChanged(capture(edgeChanged)) } returns Unit }
  private val jobs = mockk<AsyncJobExecutor> { every { submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() } }

  private val towns = TownRoads(roads, mockk(), repository, macroGraph, jobs, mockk(), measureAtBoot = false)

  @Test
  fun `a road is measured once and kept, both ways`() {
    assertEquals(3.0, towns.km(1, 2))
    assertEquals(3.0, towns.km(2, 1))

    verify(exactly = 1) { roads.road(1, 2) }
    assertEquals("5,6", rows.single().edges)
  }

  @Test
  fun `a road edge that changed has the roads across it measured again`() {
    towns.km(1, 2)
    every { roads.road(1, 2) } returns RoadDistance.Road(4.5, listOf(7))

    edgeChanged.captured(6)

    assertEquals(4.5, towns.km(1, 2))
    assertEquals(4.5, rows.single().km)
  }

  @Test
  fun `a change to an edge no road crosses measures nothing`() {
    towns.km(1, 2)

    edgeChanged.captured(99)

    verify(exactly = 1) { roads.road(1, 2) }
  }
}
