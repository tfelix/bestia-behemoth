package net.bestia.zone.cartography.chart

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.core.WorldWrap
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.coverage.SurveyGrid
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ChartedGroundTest {

  private val before = coverage()
  private val after = coverage()
  private val loading = CountDownLatch(1)
  private val mayLoad = CountDownLatch(1)
  private val charts = mockk<ChartService>()
  private val ground = ChartedGround(charts)
  private val callers = Executors.newCachedThreadPool()

  @AfterEach
  fun stop() {
    mayLoad.countDown()
    callers.shutdownNow()
  }

  @Test
  fun `many requests at once load a master's charts once`() {
    every { charts.inventoryCoverage(MASTER) } answers { heldUp(before) }

    val asked = (1..10).map { ask() }
    assertTrue(loading.await(5, TimeUnit.SECONDS))
    mayLoad.countDown()

    for (answer in asked) assertSame(before, answer.get(5, TimeUnit.SECONDS))
    verify(exactly = 1) { charts.inventoryCoverage(MASTER) }
  }

  @Test
  fun `charts that change during a load are read again`() {
    every { charts.inventoryCoverage(MASTER) } answers { heldUp(before) } andThen after

    val asked = ask()
    assertTrue(loading.await(5, TimeUnit.SECONDS))
    ground.onChartsChanged(ChartsChangedEvent(this, MASTER))

    assertSame(after, ground.of(MASTER), "a request after the change joined the load from before it")
    mayLoad.countDown()
    assertSame(before, asked.get(5, TimeUnit.SECONDS))
    assertSame(after, ground.of(MASTER), "the load from before the change was stored over the new one")
  }

  @Test
  fun `a load that failed is not kept`() {
    every { charts.inventoryCoverage(MASTER) } throws IllegalStateException("no database") andThen after

    assertThrows<IllegalStateException> { ground.of(MASTER) }
    assertSame(after, ground.of(MASTER))
  }

  private fun ask(): CompletableFuture<Coverage> {
    return CompletableFuture.supplyAsync({ ground.of(MASTER) }, callers)
  }

  private fun heldUp(coverage: Coverage): Coverage {
    loading.countDown()
    mayLoad.await(5, TimeUnit.SECONDS)
    return coverage
  }

  private fun coverage(): Coverage {
    return Coverage(SurveyGrid(WorldWrap(WorldConfig(seed = 1L, widthCells = 128, heightCells = 128))))
  }

  private companion object {
    const val MASTER = 7L
  }
}
