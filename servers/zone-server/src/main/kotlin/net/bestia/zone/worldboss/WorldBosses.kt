package net.bestia.zone.worldboss

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import net.bestia.zone.worldboss.persistence.StoredWorldBoss
import net.bestia.zone.worldboss.persistence.StoredWorldBossRepository
import org.springframework.context.event.EventListener
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * Every world boss that is or was awake in this world. Stored in the database, which all nodes share, and read from
 * memory. What another node changed is seen with the next [refresh].
 */
@Component
class WorldBosses(
  private val repository: StoredWorldBossRepository,
  private val worldService: WorldService,
  private val jobs: AsyncJobExecutor,
) {

  private val states = ConcurrentHashMap<Long, WorldBossState>()

  /** How many changes this node has made to each boss, and how many of them are not stored yet. */
  private val changes = ConcurrentHashMap<Long, Int>()
  private val unsaved = ConcurrentHashMap<Long, Int>()

  /** From memory, so the tick may ask. */
  fun states(): Collection<WorldBossState> {
    return states.values
  }

  /** From memory, so the tick may ask. */
  fun of(bossId: Long): WorldBossState? {
    return states[bossId]
  }

  /**
   * Changes a boss at once in memory and later in the database. From any thread.
   *
   * @param change is run again on the stored boss, which another node may have changed, so it must work from the
   *   state it is given alone
   */
  fun change(bossId: Long, change: (WorldBossState) -> WorldBossState) {
    if (!states.containsKey(bossId)) return

    countChange(bossId)
    states.computeIfPresent(bossId) { _, state -> change(state) }
    store(bossId) {
      val row = repository.findById(bossId).orElse(null) ?: return@store
      change(WorldBossState.of(row)).writeTo(row)
      repository.saveAndFlush(row)
    }
  }

  /** A boss that is awake from now on. Does nothing when it is known already. From any thread. */
  fun enter(state: WorldBossState) {
    if (states.containsKey(state.id)) return

    countChange(state.id)
    states.putIfAbsent(state.id, state)
    store(state.id) {
      if (repository.existsById(state.id)) return@store
      val row = StoredWorldBoss(worldId = worldId(), pipelineVersion = pipelineVersion())
      state.writeTo(row)
      repository.saveAndFlush(row)
    }
  }

  /** Reads what the database says now, but for the bosses this node is changing. Off the tick. */
  fun refresh() {
    // Taken before the read: a change stored during it may be missing from what was read.
    val known = HashMap(changes)
    val unsavedBefore = HashSet(unsaved.keys)
    val stored = repository.findAll().filter(::isOfThisWorld).associateBy { it.bossId }

    (states.keys + stored.keys).forEach { bossId ->
      states.compute(bossId) { _, state ->
        val isOutdated = bossId in unsavedBefore || changes[bossId] != known[bossId]
        if (isOutdated) state else stored[bossId]?.let(WorldBossState::of)
      }
    }
  }

  /** A row of another world or build names a lair that is gone or is now a different one. Off the tick. */
  fun forgetOtherWorlds() {
    val stale = repository.findAll().filterNot(::isOfThisWorld)
    if (stale.isEmpty()) return

    LOG.info { "Dropping ${stale.size} world boss row(s) of an earlier world" }
    repository.deleteAll(stale)
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    states.clear()
  }

  /** Before the change itself, or a [refresh] in between would take it back. */
  private fun countChange(bossId: Long) {
    changes.merge(bossId, 1, Int::plus)
    unsaved.merge(bossId, 1, Int::plus)
  }

  private fun store(bossId: Long, write: () -> Unit) {
    jobs.submit(bossId) {
      try {
        writeAgainIfOutrun(write)
      } finally {
        unsaved.computeIfPresent(bossId) { _, count -> (count - 1).takeIf { it > 0 } }
      }
    }
  }

  private fun writeAgainIfOutrun(write: () -> Unit) {
    repeat(ATTEMPTS - 1) {
      try {
        return write()
      } catch (_: OptimisticLockingFailureException) {
        // Read anew by the next round.
      }
    }

    write()
  }

  private fun isOfThisWorld(row: StoredWorldBoss): Boolean {
    return row.worldId == worldId() && row.pipelineVersion == pipelineVersion()
  }

  private fun worldId(): Long {
    return worldService.record.id
  }

  private fun pipelineVersion(): Long {
    return worldService.generated.world.pipelineVersion
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    const val ATTEMPTS = 5
  }
}
