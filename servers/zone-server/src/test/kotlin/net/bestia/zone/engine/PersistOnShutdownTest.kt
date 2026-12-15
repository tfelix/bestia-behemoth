package net.bestia.zone.engine

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.WriteFence
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.economy.SettlementTreasuries
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.ground.GroundLevelStore
import net.bestia.zone.water.WaterJournal
import net.bestia.zone.world.stream.ChunkEditJournal
import org.junit.jupiter.api.Test
import net.bestia.zone.persistence.EntityPersistenceService
import net.bestia.zone.water.WaterService
import net.bestia.zone.world.mana.ManaJournal

class PersistOnShutdownTest {

  private val world = testWorld()
  private val engine = mockk<ZoneEngine>(relaxed = true)
  private val worldView = mockk<WorldView>().also {
    every { it.read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(world) }
  }
  private val persistence = mockk<EntityPersistenceService>(relaxed = true)
  private val economy = mockk<SettlementEconomyService>(relaxed = true)
  private val treasuries = mockk<SettlementTreasuries>(relaxed = true)
  private val reserve = mockk<WorldReserve>(relaxed = true)
  private val water = mockk<WaterService>(relaxed = true)
  private val waterJournal = mockk<WaterJournal>(relaxed = true)
  private val chunkEdits = mockk<ChunkEditJournal>(relaxed = true)
  private val wear = mockk<GroundLevelStore>(relaxed = true)
  private val blood = mockk<GroundLevelStore>(relaxed = true)
  private val manaJournal = mockk<ManaJournal>(relaxed = true)
  private val executor = mockk<AsyncJobExecutor>(relaxed = true)

  private val sut =
    PersistOnShutdown(
      engine, worldView, persistence, economy, treasuries, reserve, water, waterJournal, chunkEdits, manaJournal,
      listOf(wear, blood), executor
    )

  @Test
  fun `a node that lost its id stops the tick and saves nothing`() {
    val lost = PersistOnShutdown(
      engine, worldView, persistence, economy, treasuries, reserve, water, waterJournal, chunkEdits, manaJournal,
      listOf(wear, blood), executor, WriteFence { WriteFence.State.LOST }
    )
    lost.start()

    lost.stop()

    verify { engine.stop() }
    verify(exactly = 0) { persistence.syncAll(any()) }
    verify(exactly = 0) { chunkEdits.flushDirty() }
  }

  @Test
  fun `the tick stops, then everything is saved, then the writes are given time to land`() {
    sut.start()

    sut.stop()

    verifyOrder {
      engine.stop()
      persistence.syncAll(world)
      economy.flush()
      reserve.flush()
      water.commitAll()
      waterJournal.flush()
      chunkEdits.flushDirty()
      wear.flushDirty()
      blood.flushDirty()
      manaJournal.flush()
      executor.shutdown(timeoutSeconds = any())
    }
  }
}
