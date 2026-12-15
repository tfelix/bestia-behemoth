package net.bestia.zone.engine

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.WriteFence
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.economy.SettlementTreasuries
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.ground.GroundLevelStore
import net.bestia.zone.water.WaterJournal
import net.bestia.zone.world.stream.ChunkEditJournal
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component
import net.bestia.zone.persistence.EntityPersistenceService
import net.bestia.zone.water.WaterService
import net.bestia.zone.world.mana.ManaJournal

/**
 * Saves what changed since the last periodic save when the server stops: the tick is stopped first, so
 * nothing changes while the world is read, then the DB executor gets time to write it all.
 *
 * A [SmartLifecycle] rather than `@PreDestroy`, because lifecycle beans stop before any bean is destroyed,
 * so the executor and the repositories are all still there.
 */
@Component
class PersistOnShutdown(
  private val engine: ZoneEngine,
  private val world: WorldView,
  private val persistence: EntityPersistenceService,
  private val economy: SettlementEconomyService,
  private val treasuries: SettlementTreasuries,
  private val reserve: WorldReserve,
  private val water: WaterService,
  private val waterJournal: WaterJournal,
  private val chunkEdits: ChunkEditJournal,
  private val manaJournal: ManaJournal,
  private val groundLevels: List<GroundLevelStore>,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val fence: WriteFence = WriteFence.OPEN,
) : SmartLifecycle {

  @Volatile
  private var running = false

  override fun start() {
    running = true
  }

  override fun stop() {
    running = false
    engine.stop()

    if (fence.state() == WriteFence.State.LOST) {
      LOG.error { "This node lost its id: the world is not saved, another process holds it" }
      asyncJobExecutor.shutdown(timeoutSeconds = 0)
      return
    }

    LOG.info { "Saving the world before shutdown" }
    world.read {
      persistence.syncAll(this)
      economy.flush()
      treasuries.flush()
      reserve.flush()
      // Into the chunks first, so the edit flush below writes the water the simulation still held.
      water.commitAll()
      waterJournal.flush()
      chunkEdits.flushDirty()
      groundLevels.forEach { it.flushDirty() }
      manaJournal.flush()
    }
    asyncJobExecutor.shutdown(timeoutSeconds = DRAIN_SECONDS)

    LOG.info { "World saved, ${asyncJobExecutor.rejectedJobs} write(s) were dropped over the server's lifetime" }
  }

  override fun isRunning(): Boolean {
    return running
  }

  /** Stops early, before anything it relies on. */
  override fun getPhase(): Int {
    return Int.MAX_VALUE - 1
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
    const val DRAIN_SECONDS = 30L
  }
}
