package net.bestia.zone.worldboss

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldboss.agenda.WorldBossNews
import org.springframework.stereotype.Service
import java.time.Clock

/**
 * What follows when a world boss dies or is caught. One that players defeat is gone for the rest of the world. Any
 * other death, like a fall or the cold, only takes it away for a while. Called on the tick.
 */
@Service
class WorldBossDefeats(
  private val bosses: WorldBosses,
  private val fates: WorldBossFates,
  private val news: WorldBossNews,
  private val bestiaClock: BestiaClock,
  private val clock: Clock = Clock.systemUTC(),
) {

  /**
   * @param account whose master and bestias did most of it
   * @param by the master or bestia who did most of it, for the history
   */
  fun byPlayers(world: World, bossId: Long, account: Long, by: EntityId?, caught: Boolean = false) {
    val state = bosses.of(bossId)?.takeIf { it.defeat == null } ?: return
    val at = clock.instant()

    bosses.change(bossId) { it.defeated(account, at) }
    state.raid?.let { news.drivenOff(it.settlement) }
    fates.defeated(world, state.bestiaId, by, caught)
    LOG.info { "World boss ${state.bestiaId} ($bossId) defeated by account $account" }
  }

  fun byNobody(bossId: Long) {
    val now = bestiaClock.now().absoluteSecond

    bosses.change(bossId) { it.lost(now, ABSENT_SECONDS) }
    LOG.info { "World boss $bossId died, but not by players, and will be back" }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    /** An hour and a half of real time. */
    const val ABSENT_SECONDS = 270 * 60L
  }
}
