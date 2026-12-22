package net.bestia.zone.worldboss

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldboss.agenda.BossRoutines
import org.springframework.stereotype.Service
import kotlin.random.Random

/**
 * The world bosses that walk free since their seal broke. Such a boss makes its lair where the seal was. That lair is
 * no feature of the world, so whatever keys a boss by its lair - a bounty, slain tracking - keys it by [boardIdOf]
 * instead.
 */
@Service
class FreedWorldBosses(
  private val monsters: WorldBossMonsters,
  private val bosses: WorldBosses,
  private val routines: BossRoutines,
  private val clock: BestiaClock,
  private val random: Random = Random.Default,
) {

  /** A freed boss that is in the world now, with a body or without. */
  data class Standing(val boardId: Long, val speciesId: Long, val at: Point)

  /**
   * The id a freed boss of [speciesId] goes by in place of a lair's feature id, or null for a species that is no
   * world boss. Negative, so it never names a real feature.
   */
  fun boardIdOf(speciesId: Long): Long? {
    return monsters.monsterOf(speciesId)?.let { -(it + 1L) }
  }

  /** The seal at [at] broke, on the open ground, and lets out the boss of [speciesId]. */
  fun free(speciesId: Long, at: Vec3L) {
    val boardId = boardIdOf(speciesId) ?: return
    val now = clock.now().absoluteSecond
    val nextRaidAt = routines.of(speciesId).raids.nextAfter(now, random)

    bosses.enter(WorldBossState.awake(boardId, speciesId, Point(at.x, at.y), now, STAYS_SECONDS, nextRaidAt))
  }

  fun standing(): List<Standing> {
    val now = clock.now().absoluteSecond

    return bosses.states().filter { it.id < 0 && it.isAbout }.map { Standing(it.id, it.bestiaId, it.positionAt(now)) }
  }

  private companion object {
    /** Half a real hour, so those who saw the seal break find it still there. */
    const val STAYS_SECONDS = 90 * 60L
  }
}
