package net.bestia.zone.worldboss.agenda

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.config.BootCompletion
import net.bestia.zone.config.SchedulingConfig
import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldboss.WorldBossLairService
import net.bestia.zone.worldboss.WorldBossState
import net.bestia.zone.worldboss.WorldBosses
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import kotlin.math.ceil
import kotlin.random.Random

/**
 * Leads every world boss through its day, whether or not anybody is near: when it moves on, where to and by which
 * way. Off the tick, and decided by one node. Its body is `WorldBossBodies`' business.
 */
@Service
class BossPlanner(
  private val lairs: WorldBossLairService,
  private val bosses: WorldBosses,
  private val routines: BossRoutines,
  private val territory: BossTerritory,
  private val raids: BossRaids,
  private val news: WorldBossNews,
  private val bestias: BestiaCatalogue,
  private val boot: BootCompletion,
  private val clock: BestiaClock,
  private val leases: JobLeases = JobLeases.ALL_HELD,
  private val random: Random = Random.Default,
) {

  @Scheduled(fixedDelay = RUN_EVERY_MS, initialDelay = RUN_EVERY_MS, scheduler = SchedulingConfig.PLANNING)
  fun run() {
    if (!boot.isComplete) return

    bosses.refresh()
    if (leases.holds(JobLeases.DIRECTING)) runAt(clock.now().absoluteSecond)
  }

  /** One run at Bestia second [now]. */
  fun runAt(now: Long) {
    lairs.lairs.filter { bosses.of(it.identity.featureId) == null }.forEach { bosses.enter(newBoss(it, now)) }
    bosses.states().filter { it.defeat == null }.forEach { decide(it, now) }
  }

  private fun newBoss(lair: WorldBossLairService.Lair, now: Long): WorldBossState {
    val nextRaidAt = routines.of(lair.bestiaId).raids.nextAfter(now, random)

    return WorldBossState.awake(lair.identity.featureId, lair.bestiaId, lair.spot, now, seconds = 0, nextRaidAt)
  }

  private fun decide(state: WorldBossState, now: Long) {
    if (state.heldSince != null) {
      if (now >= state.heldUntil) bosses.change(state.id) { it.released(now) }
      return
    }
    val routine = routines.of(state.bestiaId)
    if (state.raid != null) {
      val gaveUp = state.activity != BossActivity.RAID || state.healthAt(now) < WOUNDED
      if (gaveUp) endRaid(state, state.raid, routine, now) else if (now >= state.until) raidOn(state, state.raid, routine, now)
      return
    }

    val planned = routine.activityAt(hourOf(now))
    val isOvertaken = state.activity.isRoutine && state.activity != planned && state.hasArrived(now)
    if (now < state.until && !isOvertaken) return

    val isHome = state.positionAt(now) == state.lair
    when {
      state.activity == BossActivity.ABSENT || state.healthAt(now) < WOUNDED -> recover(state, now)
      state.activity == BossActivity.RETURN && !isHome -> goHome(state, BossActivity.RETURN, HOME_AGAIN_SECONDS, now)
      now >= state.nextRaidAt && setOutToRaid(state, routine, now) -> Unit
      else -> follow(state, routine, planned, now)
    }
  }

  private fun follow(state: WorldBossState, routine: BossRoutine, planned: BossActivity, now: Long) {
    when (planned) {
      BossActivity.REST -> goHome(state, BossActivity.REST, UNTIL_THE_NEXT_ENTRY, now)
      BossActivity.HUNT -> roam(state, planned, HUNT_SECONDS, now) {
        territory.huntingGround(state, routine, random) ?: territory.patrolSpot(state, routine, random)
      }
      // It eats what it caught, where it caught it.
      BossActivity.FEED -> stay(state, planned, UNTIL_THE_NEXT_ENTRY, now)
      else -> roam(state, planned, random.nextLong(PATROL_STOP_SECONDS.first, PATROL_STOP_SECONDS.last), now) {
        territory.patrolSpot(state, routine, random)
      }
    }
  }

  /** Off to the first spot of [pick] there is a way to, or a while longer where it is. */
  private fun roam(state: WorldBossState, activity: BossActivity, staySeconds: Long, now: Long, pick: () -> Point?) {
    repeat(TRIED_SPOTS) {
      val spot = pick() ?: return@repeat
      if (setOut(state, activity, spot, staySeconds, now)) return
    }

    LOG.debug { "World boss ${state.id} finds no way to anywhere and stays where it is" }
    stay(state, activity, STAY_LONGER_SECONDS, now)
  }

  private fun recover(state: WorldBossState, now: Long) {
    val missing = (HEALED - state.healthAt(now)).coerceAtLeast(0.0)
    goHome(state, BossActivity.RECOVER, (missing * WorldBossState.FULL_HEAL_SECONDS).toLong(), now)
  }

  private fun goHome(state: WorldBossState, activity: BossActivity, staySeconds: Long, now: Long) {
    if (setOut(state, activity, state.lair, staySeconds, now)) return

    // Whatever brought it here, its lair is where it belongs, so it does not look for a way for ever.
    LOG.warn { "World boss ${state.id} finds no way home and goes straight" }
    val straight = GroundRoute(listOf(state.positionAt(now), state.lair))
    advance(state) { it.setOut(activity, straight, walkSeconds(it, straight), staySeconds, now) }
  }

  private fun setOutToRaid(state: WorldBossState, routine: BossRoutine, now: Long): Boolean {
    val target = raids.firstTarget(state.positionAt(now))
    if (target != null && raid(state, target, gone = emptyList(), now)) {
      LOG.info { "World boss ${state.id} marches on settlement ${target.settlement}" }
      news.marchesOn(target.settlement)
      return true
    }

    LOG.debug { "World boss ${state.id} finds no town to march on" }
    advance(state) { it.withoutRaid(nextRaidAt = routine.raids.nextAfter(now, random)) }
    return false
  }

  /** The house it stood at is down. On to the next one, or home when it has had enough. */
  private fun raidOn(state: WorldBossState, raid: WorldBossState.Raid, routine: BossRoutine, now: Long) {
    val hasEnough = raid.buildings.size >= routine.raids.buildings
    val next = if (hasEnough) null else raids.nextTarget(raid, state.positionAt(now))
    if (next != null && raid(state, next, gone = raid.buildings, now)) return

    LOG.info { "World boss ${state.id} leaves settlement ${raid.settlement} with ${raid.buildings.size} house(s) wrecked" }
    news.raided(raid.settlement)
    advance(state) { it.returning(now).withoutRaid(nextRaidAt = routine.raids.nextAfter(now, random)) }
  }

  /** Players drove it off, or hurt it so badly that it leaves on its own. */
  private fun endRaid(state: WorldBossState, raid: WorldBossState.Raid, routine: BossRoutine, now: Long) {
    LOG.info { "World boss ${state.id} was driven off settlement ${raid.settlement}" }
    news.drivenOff(raid.settlement)
    advance(state) { it.returning(now).withoutRaid(nextRaidAt = routine.raids.nextAfter(now, random)) }
  }

  /** @param gone the houses this raid wrecked before */
  private fun raid(state: WorldBossState, target: BossRaids.Target, gone: List<Long>, now: Long): Boolean {
    val way = territory.way(state, state.positionAt(now), target.at) ?: return false
    val raid = WorldBossState.Raid(target.settlement, gone + target.building)
    advance(state) { it.setOut(BossActivity.RAID, way, walkSeconds(it, way), WRECK_SECONDS, now).copy(raid = raid) }

    return true
  }

  private fun setOut(state: WorldBossState, activity: BossActivity, to: Point, staySeconds: Long, now: Long): Boolean {
    val from = state.positionAt(now)
    val way = if (from == to) GroundRoute(listOf(to)) else territory.way(state, from, to) ?: return false
    advance(state) { it.setOut(activity, way, walkSeconds(it, way), staySeconds, now) }

    return true
  }

  private fun stay(state: WorldBossState, activity: BossActivity, seconds: Long, now: Long) {
    val here = GroundRoute(listOf(state.positionAt(now)))
    advance(state) { it.setOut(activity, here, walkSeconds = 0, staySeconds = seconds, now = now) }
  }

  /** Unless something happened to the boss since it was looked at: a fight, a death, a step another node took. */
  private fun advance(seen: WorldBossState, step: (WorldBossState) -> WorldBossState) {
    bosses.change(seen.id) { current ->
      val isAsSeen = current.since == seen.since && current.activity == seen.activity &&
        current.heldSince == null && current.defeat == null
      if (isAsSeen) step(current) else current
    }
  }

  /** Bestia seconds the boss of [state] walks for [way]. */
  private fun walkSeconds(state: WorldBossState, way: GroundRoute): Long {
    val pace = bestias.byId(state.bestiaId).moveSpeed * STROLL

    return ceil(way.length / pace * clock.speedFactor).toLong()
  }

  private fun hourOf(second: Long): Int {
    return (second.mod(SECONDS_PER_DAY) / SECONDS_PER_HOUR).toInt()
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** Three Bestia minutes of walking pass between two runs, so a step may end that much late. */
    private const val RUN_EVERY_MS = 10_000L

    private const val SECONDS_PER_HOUR = 3_600L
    private const val SECONDS_PER_DAY = 24 * SECONDS_PER_HOUR

    /** Under this share of its health it goes home whatever the hour, and stays until it is back at [HEALED]. */
    const val WOUNDED = 0.35
    const val HEALED = 0.9

    /** How much of its speed it walks at. Its body has to keep up while it finds its way round trees. */
    private const val STROLL = 0.7

    /** A Bestia minute is twenty real seconds. */
    private val PATROL_STOP_SECONDS = 10 * 60L..40 * 60L
    private const val HUNT_SECONDS = 90 * 60L
    private const val STAY_LONGER_SECONDS = 30 * 60L
    private const val HOME_AGAIN_SECONDS = 30 * 60L
    private const val UNTIL_THE_NEXT_ENTRY = SECONDS_PER_DAY

    /** How long it takes to bring a house down: five real minutes, time for somebody to come and stop it. */
    const val WRECK_SECONDS = 15 * 60L

    /** Each try may survey a way for seconds. */
    private const val TRIED_SPOTS = 4
  }
}
