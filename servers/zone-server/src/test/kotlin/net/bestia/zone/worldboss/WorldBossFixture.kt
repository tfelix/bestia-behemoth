package net.bestia.zone.worldboss

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.config.BootCompletion
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.spawn.ecs.DenIdentity
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import net.bestia.zone.worldboss.agenda.BossActivity
import net.bestia.zone.worldboss.agenda.BossPlanner
import net.bestia.zone.worldboss.agenda.BossRaids
import net.bestia.zone.worldboss.agenda.BossRoutine
import net.bestia.zone.worldboss.agenda.BossRoutines
import net.bestia.zone.worldboss.agenda.BossTerritory
import net.bestia.zone.worldboss.agenda.WorldBossNews
import net.bestia.zone.worldboss.persistence.StoredWorldBoss
import net.bestia.zone.worldboss.persistence.StoredWorldBossRepository
import java.util.Optional
import kotlin.random.Random

/** One boss in a lair on flat ground with straight ways, the table in memory and a clock a test sets. */
class WorldBossFixture {

  val rows = HashMap<Long, StoredWorldBoss>()
  private val table = mockk<StoredWorldBossRepository> {
    every { findAll() } answers { rows.values.map(::copyOf).also { afterRead() } }
    every { findById(any()) } answers { Optional.ofNullable(rows[firstArg()]) }
    every { existsById(any()) } answers { firstArg<Long>() in rows }
    every { saveAndFlush(any<StoredWorldBoss>()) } answers { firstArg<StoredWorldBoss>().also { rows[it.bossId] = it } }
    every { deleteAll(any<Iterable<StoredWorldBoss>>()) } answers {
      firstArg<Iterable<StoredWorldBoss>>().toList().forEach { rows.remove(it.bossId) }
    }
  }

  /** Database jobs run at once, unless a test holds them back in [waitingJobs]. */
  var holdsJobs = false
  val waitingJobs = ArrayDeque<() -> Unit>()
  private val jobs = mockk<AsyncJobExecutor> {
    every { submit(any(), any()) } answers { if (holdsJobs) waitingJobs.add(secondArg()) else secondArg<() -> Unit>()() }
  }

  /** Runs after the table was read as a whole, before the reader gets to see it. */
  var afterRead: () -> Unit = {}

  var worldId = 7L
  val worldService = mockk<WorldService> {
    every { isLoaded } returns true
    every { record } returns mockk { every { id } answers { worldId } }
    every { generated } returns mockk { every { world } returns mockk { every { pipelineVersion } returns 3L } }
  }

  val lair = WorldBossLairService.Lair(DenIdentity(LAIR, worldId, 3), SPECIES, monster = 2, position = Vec3L(0, 0, 0))
  val lairs = mockk<WorldBossLairService> {
    every { lairs } returns listOf(lair)
    every { lairOf(any()) } answers { lair.takeIf { it.identity.featureId == firstArg() } }
  }

  val routine = BossRoutine(
    "wyrm", territoryMetres = 1_000.0,
    day = listOf(
      BossRoutine.Entry(6, BossActivity.PATROL),
      BossRoutine.Entry(12, BossActivity.HUNT),
      BossRoutine.Entry(16, BossActivity.FEED),
      BossRoutine.Entry(20, BossActivity.REST),
    ),
    raids = BossRoutine.Raids(minDays = 4, maxDays = 4, buildings = 2),
  )
  val routines = mockk<BossRoutines> { every { of(SPECIES) } returns routine }

  /** Tiles a second at full speed. */
  private val species = mockk<Bestia> {
    every { moveSpeed } returns 5f
    every { levelMin } returns 60
    every { levelMax } returns 80
  }
  val bestias = mockk<BestiaCatalogue> { every { byId(SPECIES) } returns species }

  val territory = mockk<BossTerritory> {
    every { patrolSpot(any(), any(), any()) } returns PATROL_SPOT
    every { huntingGround(any(), any(), any()) } returns HUNTING_GROUND
    every { way(any(), any(), any()) } answers { GroundRoute(listOf(secondArg(), thirdArg())) }
    every { standingAt(any()) } answers { firstArg<Point>().let { Vec3L(it.x, it.y, it.z ?: 0) } }
  }
  val raids = mockk<BossRaids>(relaxed = true) {
    every { firstTarget(any()) } returns null
    every { nextTarget(any(), any()) } returns null
  }
  val news = mockk<WorldBossNews>(relaxed = true)

  var now = 0L
  val clock = mockk<BestiaClock> {
    every { now() } answers { mockk<BestiaDateTime> { every { absoluteSecond } returns now } }
    every { speedFactor } returns 3.0
  }

  val bosses = WorldBosses(table, worldService, jobs)
  val boot = BootCompletion()
  val planner = BossPlanner(
    lairs, bosses, routines, territory, raids, news, bestias, boot, clock, random = Random(1),
  )

  private fun copyOf(row: StoredWorldBoss): StoredWorldBoss {
    return StoredWorldBoss(worldId = row.worldId, pipelineVersion = row.pipelineVersion).also { WorldBossState.of(row).writeTo(it) }
  }

  fun state(): WorldBossState {
    return bosses.of(LAIR)!!
  }

  /** One run of the planner, as long after the last as it would run by itself. */
  fun step() {
    now += PLANNER_PERIOD
    planner.runAt(now)
  }

  /** Lives on to [hour], counted from the first day's midnight. */
  fun liveUntil(hour: Double) {
    while (now < hour * HOUR) step()
  }

  companion object {
    const val LAIR = 600L
    const val SPECIES = 70L
    const val HOUR = 3_600L
    const val DAY = 24 * HOUR

    /** Ten real seconds. */
    private const val PLANNER_PERIOD = 30L

    val PATROL_SPOT = Point(400, 0)
    val HUNTING_GROUND = Point(0, 300)
  }
}
