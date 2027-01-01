package net.bestia.zone.world.mana

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.ServerJobKey
import net.bestia.zone.world.mana.ManaField.Cell
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pass runs as a job, and what it finds is told on the tick. */
class ManaFieldSystemTest {

  private val job = ArrayList<() -> Unit>()
  private val posted = ArrayList<World.() -> Unit>()

  private val here = ManaTiers.Change(Cell(1, 1), ManaTier.entries[0], ManaTier.entries[1])
  private val onAnotherNode = ManaTiers.Change(Cell(900, 900), ManaTier.entries[0], ManaTier.entries[1])

  private val pass = mockk<ManaFieldPass>().also { every { it.run(any()) } returns listOf(here, onAnotherNode) }
  private val jobs = mockk<AsyncJobExecutor> { every { submit(any<ServerJobKey>(), any()) } answers { job += secondArg<() -> Unit>() } }
  private val worldView = mockk<WorldView> { every { post(any()) } answers { posted += firstArg<World.() -> Unit>() } }
  private val share = mockk<ManaFieldShare> {
    every { actsAt(any(), any()) } answers { firstArg<Double>() == here.cell.centreX }
  }
  private val told = ArrayList<ManaTiers.Change>()
  private val listener = mockk<ManaTierListener> {
    every { onTiersChanged(any(), any()) } answers { told += secondArg<List<ManaTiers.Change>>() }
  }

  private val world = testWorld()
  private val sut = ManaFieldSystem(pass, listOf(listener), jobs, worldView, share)

  @Test
  fun `the tick only hands the pass over, with the time since the last one`() {
    sut.update(world, 60f)
    verify(exactly = 0) { pass.run(any()) }

    job.single()()

    verify(exactly = 1) { pass.run(60.0) }
  }

  @Test
  fun `tiers that moved are told on the tick, and only where this node acts`() {
    sut.update(world, 60f)
    job.single()()
    assertTrue(told.isEmpty(), "told from the job's thread")

    posted.single()(world)

    assertEquals(listOf(here), told)
  }

  @Test
  fun `nothing is posted when no tier moved`() {
    every { pass.run(any()) } returns emptyList()

    sut.update(world, 60f)
    job.single()()

    assertTrue(posted.isEmpty())
  }
}
