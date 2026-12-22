package net.bestia.zone.worldboss

import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.worldboss.agenda.BossActivity
import net.bestia.zone.worldboss.persistence.StoredWorldBoss
import java.time.Instant

/**
 * A world boss as it was last known. Where it is and how far its wounds have closed follow from the time alone, so
 * nothing has to be written while it walks or rests. Immutable, so any thread may look at it.
 *
 * @property route the way to where it does its [activity]; a single point when it is there already
 * @property health share of its full health, 0 to 1, at [healthAt]
 * @property heldSince a fight stopped its agenda then, null while it goes on
 */
data class WorldBossState(
  val id: Long,
  val bestiaId: Long,
  val lair: Point,
  val activity: BossActivity,
  val route: GroundRoute,
  val since: Long,
  val arrives: Long,
  val until: Long,
  val health: Double,
  val healthAt: Long,
  val nextRaidAt: Long,
  val heldSince: Long? = null,
  val heldUntil: Long = 0,
  val raid: Raid? = null,
  val defeat: Defeat? = null,
) {

  /** @property buildings the prop ids of those it went for, the last being the one it wrecks or walks to now */
  data class Raid(val settlement: Int, val buildings: List<Long>)

  /** @property by the account that did most of it */
  data class Defeat(val by: Long, val at: Instant)

  /** Somewhere in the world, with or without a body. */
  val isAbout: Boolean
    get() {
      return defeat == null && activity != BossActivity.ABSENT
    }

  fun positionAt(second: Long): Point {
    val duration = (arrives - since).toDouble()
    if (duration <= 0.0) return route.points.last()

    return route.at((agendaTime(second) - since) / duration * route.length)
  }

  /** Whether it has reached the place of its [activity]. */
  fun hasArrived(second: Long): Boolean {
    return agendaTime(second) >= arrives
  }

  fun isRestingAt(second: Long): Boolean {
    val rests = activity == BossActivity.REST || activity == BossActivity.RECOVER

    return rests && hasArrived(second)
  }

  /**
   * Whether the building of its raid comes down now. A little before the raid moves on, as the node that brings it
   * down may hear of the next step late.
   */
  fun isWreckingAt(second: Long): Boolean {
    return raid != null && activity == BossActivity.RAID && agendaTime(second) >= until - WRECK_LEAD_SECONDS
  }

  /** It heals only while it rests in its lair. */
  fun healthAt(second: Long): Double {
    if (!isRestingAt(second)) return health
    val rested = agendaTime(second) - maxOf(arrives, healthAt)

    return (health + rested.coerceAtLeast(0).toDouble() / FULL_HEAL_SECONDS).coerceAtMost(1.0)
  }

  /** Off along [way] at Bestia second [now], to do [next] at its end for [staySeconds]. */
  fun setOut(next: BossActivity, way: GroundRoute, walkSeconds: Long, staySeconds: Long, now: Long): WorldBossState {
    return copy(
      activity = next, route = way,
      since = now, arrives = now + walkSeconds, until = now + walkSeconds + staySeconds,
      health = healthAt(now), healthAt = now,
      heldSince = null,
    )
  }

  fun hurt(share: Double, now: Long): WorldBossState {
    return copy(health = share.coerceIn(0.0, 1.0), healthAt = now)
  }

  /** In a fight, so its agenda waits for [seconds] more. */
  fun held(share: Double, now: Long, seconds: Long): WorldBossState {
    return hurt(share, now).copy(heldSince = heldSince ?: now, heldUntil = now + seconds)
  }

  /** The fight is over and the agenda goes on where it stopped. */
  fun released(now: Long): WorldBossState {
    val waited = now - (heldSince ?: return this)

    return copy(since = since + waited, arrives = arrives + waited, until = until + waited, heldSince = null)
  }

  /** Back to its lair, by a way the planner still has to find. */
  fun returning(now: Long): WorldBossState {
    return setOut(BossActivity.RETURN, GroundRoute(listOf(positionAt(now))), walkSeconds = 0, staySeconds = 0, now = now)
  }

  /** Its raid is over, and [nextRaidAt] is when the next one begins. */
  fun withoutRaid(nextRaidAt: Long): WorldBossState {
    return copy(raid = null, nextRaidAt = nextRaidAt)
  }

  /** It died of something no player did. It crawls back to its lair, badly hurt, and is seen again after [seconds]. */
  fun lost(now: Long, seconds: Long): WorldBossState {
    return copy(
      activity = BossActivity.ABSENT, route = GroundRoute(listOf(lair)),
      since = now, arrives = now, until = now + seconds,
      health = LOST_HEALTH, healthAt = now,
      heldSince = null, raid = null,
    )
  }

  fun defeated(by: Long, at: Instant): WorldBossState {
    return copy(defeat = Defeat(by, at), heldSince = null, raid = null)
  }

  /** The time its agenda has got to: a fight stops it. */
  private fun agendaTime(second: Long): Long {
    return minOf(second, heldSince ?: second)
  }

  fun writeTo(row: StoredWorldBoss) {
    row.bossId = id
    row.bestiaId = bestiaId
    row.lairX = lair.x
    row.lairY = lair.y
    row.lairZ = lair.z
    row.activity = activity
    row.route = route.encode()
    row.sinceSecond = since
    row.arrivesSecond = arrives
    row.untilSecond = until
    row.health = health
    row.healthAtSecond = healthAt
    row.heldSinceSecond = heldSince
    row.heldUntilSecond = heldUntil
    row.raidSettlement = raid?.settlement
    row.raidBuildings = raid?.buildings?.joinToString(",")
    row.nextRaidSecond = nextRaidAt
    row.defeatedBy = defeat?.by
    row.defeatedAt = defeat?.at
  }

  companion object {
    /** One Bestia day in its lair closes any wound. */
    const val FULL_HEAL_SECONDS = 24 * 3_600L

    private const val LOST_HEALTH = 0.1

    /** Forty real seconds. */
    private const val WRECK_LEAD_SECONDS = 120L

    /** A boss that wakes in [lair] and stays there for [seconds] before its days begin. */
    fun awake(id: Long, bestiaId: Long, lair: Point, now: Long, seconds: Long, nextRaidAt: Long): WorldBossState {
      return WorldBossState(
        id = id,
        bestiaId = bestiaId,
        lair = lair,
        activity = BossActivity.RETURN,
        route = GroundRoute(listOf(lair)),
        since = now, arrives = now, until = now + seconds,
        health = 1.0, healthAt = now,
        nextRaidAt = nextRaidAt,
      )
    }

    fun of(row: StoredWorldBoss): WorldBossState {
      val settlement = row.raidSettlement
      val buildings = row.raidBuildings
      val defeatedBy = row.defeatedBy

      return WorldBossState(
        id = row.bossId,
        bestiaId = row.bestiaId,
        lair = Point(row.lairX, row.lairY, row.lairZ),
        activity = row.activity,
        route = GroundRoute.decode(row.route),
        since = row.sinceSecond,
        arrives = row.arrivesSecond,
        until = row.untilSecond,
        health = row.health,
        healthAt = row.healthAtSecond,
        nextRaidAt = row.nextRaidSecond,
        heldSince = row.heldSinceSecond,
        heldUntil = row.heldUntilSecond,
        raid = if (settlement == null || buildings == null) null else Raid(settlement, buildings.split(",").map { it.toLong() }),
        defeat = defeatedBy?.let { Defeat(it, row.defeatedAt ?: Instant.EPOCH) },
      )
    }
  }
}
