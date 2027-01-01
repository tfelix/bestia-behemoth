package net.bestia.zone.spawn.ecs.ambient

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ai.ecs.AiThrottleable
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.PersistedEntityDeletionQueue
import net.bestia.zone.geometry.CellKey
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.anchor.SimulationAnchor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import net.bestia.zone.ecs.core.EcsWorld

/**
 * The lifecycle of the baseline population: filling in around a player, and emptying out behind them.
 *
 * Ticks are paced at the real `dt` rather than a coarse one, for `SpawnerSystemTest`'s reason: this system
 * runs on `Schedule.EverySeconds(0.25f)`, and driving it with second-long steps would assert the scheduler's
 * arithmetic instead of the behaviour.
 *
 * The resolver is real. It is a pure function of a seed and a lattice, and the interesting properties here -
 * that a site comes back in the same place, that the budget is respected - are about the two working
 * together. What is faked is the world underneath it, so no terrain has to be generated.
 */
class AmbientSpawnerSystemTest {

  private val deletionQueue = PersistedEntityDeletionQueue()
  private val spawner = mockk<BestiaEntitySpawner>()
  private val resolver = mockk<AmbientSiteResolver>()
  private val lattice = AmbientSiteLattice(SEED, SPACING)

  private val config = AmbientSpawnConfig(
    spacingTiles = SPACING,
    activationRadiusTiles = 120,
    spawnsPerPass = 4,
    unloadDelaySeconds = 60f,
    respawnDelaySeconds = 120f
  )

  private val sut = AmbientSpawnerSystem(spawner, resolver, config)
  private val world: EcsWorld = testWorld(systems = listOf(sut))

  /** Every creature the mocked spawner produced, with the position it was asked for. */
  private val spawnedAt = mutableMapOf<EntityId, Vec3L>()

  init {
    every { resolver.lattice } returns lattice
    every { resolver.siteAt(any()) } answers {
      val cell = firstArg<CellKey>()
      val cellX = cell.x.toLong()
      val cellY = cell.y.toLong()
      AmbientSite(
        cell = cell,
        bestiaId = 1L,
        position = Vec3L(lattice.siteX(cellX, cellY), lattice.siteY(cellX, cellY), 0),
        throttleable = true
      )
    }
    every { spawner.spawnMob(any(), any<Long>(), any(), any(), any(), any()) } answers {
      val position = thirdArg<Vec3L>()
      world.createEntity { }.also { spawnedAt[it] = position }
    }
  }

  @Test
  fun `nothing is stocked while no player has picked a master`() {
    tick(2f)

    assertEquals(0, sut.liveCount)
    verify(exactly = 0) { spawner.spawnMob(any(), any<Long>(), any(), any(), any(), any()) }
  }

  @Test
  fun `a player fills the country around them`() {
    player(Vec3L(0, 0, 0))

    tick(5f)

    assertTrue(sut.liveCount > 10, "only ${sut.liveCount} creature(s) around the player")
  }

  @Test
  fun `a crowd in one place asks for each site once per pass`() {
    repeat(50) { player(Vec3L(it % 5L, it / 5L, 0)) }

    tick(FIRST_PASS_SECONDS)

    // The pass asks once more for the few sites it stocks, and this one may be among them.
    verify(atMost = 2) { resolver.siteAt(CellKey(0, 0)) }
  }

  @Test
  fun `players sharing a lattice cell wake every site one of them reaches`() {
    val west = Vec3L(0, 0, 0)
    val east = Vec3L(SPACING - 1, 0, 0)
    player(west)
    player(east)

    tick(60f)

    val radius = config.activationRadiusTiles
    val reached = (-10L..10L).flatMap { cellY -> (-10L..10L).map { cellX -> cellX to cellY } }.count { (cellX, cellY) ->
      val siteX = lattice.siteX(cellX, cellY)
      val siteY = lattice.siteY(cellX, cellY)
      listOf(west, east).any { (siteX - it.x) * (siteX - it.x) + (siteY - it.y) * (siteY - it.y) <= radius * radius }
    }
    assertEquals(reached, sut.liveCount)
  }

  /** The budget is what stops a cold arrival creating a hundred and forty entities on one tick. */
  @Test
  fun `no more than the per-pass budget is created in one pass`() {
    player(Vec3L(0, 0, 0))

    tick(FIRST_PASS_SECONDS)

    assertEquals(config.spawnsPerPass, sut.liveCount)
  }

  @Test
  fun `players far apart fill up at the same time`() {
    player(Vec3L(0, 0, 0))
    player(FAR_AWAY)

    tick(2f)

    val nearFirst = spawnedAt.values.count { it.x < FAR_AWAY.x / 2 }
    val share = nearFirst.toDouble() / spawnedAt.size
    assertTrue(share in 0.2..0.8, "$nearFirst of ${spawnedAt.size} creatures went to the first player")
  }

  @Test
  fun `more groups of players get more creatures per pass, up to a limit`() {
    repeat(100) { player(Vec3L(it * 1_000L, 0, 0)) }

    tick(FIRST_PASS_SECONDS)

    assertEquals(config.maxSpawnsPerPass, sut.liveCount)
  }

  @Test
  fun `every creature is transient and carries the ambient marker`() {
    player(Vec3L(0, 0, 0))
    tick(1f)

    // `persistent = false` is the sixth argument; nothing here may end up in the persistence sweep.
    verify(exactly = 0) {
      spawner.spawnMob(any(), any<Long>(), any(), any(), any(), persistent = true)
    }
    for (id in spawnedAt.keys) {
      assertTrue(world.has(id, Ambient::class), "$id has no Ambient marker")
      assertTrue(world.has(id, AiThrottleable::class), "$id is not throttleable")
    }
  }

  /**
   * Assertions are about the original cohort rather than [AmbientSpawnerSystem.liveCount]: the player has to
   * go somewhere, and wherever it goes the system correctly stocks *that* country too.
   */
  @Test
  fun `a creature survives the player stepping away briefly`() {
    val playerId = player(Vec3L(0, 0, 0))
    tick(5f)
    val cohort = spawnedAt.keys.toList()

    move(playerId, FAR_AWAY)
    tick(config.unloadDelaySeconds / 2f)

    assertTrue(
      cohort.all { world.isAlive(it) },
      "${cohort.count { !world.isAlive(it) }} creature(s) were torn down inside the unload delay"
    )
  }

  @Test
  fun `the country empties once the unload delay has passed`() {
    val playerId = player(Vec3L(0, 0, 0))
    tick(5f)
    val cohort = spawnedAt.keys.toList()

    move(playerId, FAR_AWAY)
    tick(config.unloadDelaySeconds + 1f)

    assertTrue(
      cohort.none { world.isAlive(it) },
      "${cohort.count { world.isAlive(it) }} creature(s) outlived the unload delay"
    )
  }

  @Test
  fun `the country empties after the last player left the world`() {
    val playerId = player(Vec3L(0, 0, 0))
    tick(5f)

    world.destroy(playerId)
    tick(config.unloadDelaySeconds + 1f)

    assertEquals(0, sut.liveCount)
  }

  /**
   * The property that makes a population this dense bearable to walk through.
   *
   * A creature is a function of its lattice cell, so leaving and coming back has to put the same species
   * back on the same tile. Anything that reshuffled here would read as the wilderness churning behind the
   * player.
   */
  @Test
  fun `walking away and back puts creatures in the same places`() {
    val playerId = player(Vec3L(0, 0, 0))
    tick(10f)
    val first = spawnedAt.values.toSet()

    move(playerId, FAR_AWAY)
    tick(config.unloadDelaySeconds + 1f)
    spawnedAt.clear()

    move(playerId, Vec3L(0, 0, 0))
    tick(10f)

    assertEquals(first, spawnedAt.values.toSet())
  }

  /** Teardown must not queue a deletion: there is no row, and the queue would grow for nothing. */
  @Test
  fun `teardown never queues a persisted deletion`() {
    val playerId = player(Vec3L(0, 0, 0))
    tick(5f)

    move(playerId, FAR_AWAY)
    tick(config.unloadDelaySeconds + 1f)

    assertEquals(emptyList<EntityId>(), deletionQueue.drainAll())
  }

  /** Without the delay, standing on one spot would be an endless supply of kills. */
  @Test
  fun `a killed site stays empty for the respawn delay`() {
    player(Vec3L(0, 0, 0))
    tick(1f)

    val killed = spawnedAt.keys.first()
    val position = spawnedAt.getValue(killed)
    world.destroy(killed)
    world.tick(DT)

    tick(5f)
    assertFalse(
      spawnedAt.filterKeys { world.isAlive(it) }.any { it.value == position && it.key != killed },
      "the killed site was restocked inside the respawn delay"
    )

    tick(config.respawnDelaySeconds)
    assertTrue(
      spawnedAt.any { it.value == position && it.key != killed },
      "the killed site never came back after the respawn delay"
    )
  }

  /**
   * The respawn-delay bookkeeping is bounded, unlike the two maps beside it.
   *
   * A stamp is written when a creature dies and cleared when its site restocks. A player who kills something
   * and then walks away satisfies neither, so without a prune the map grows by one entry per kill for the
   * life of the process.
   */
  @Test
  fun `a kill in country the player then leaves does not leak bookkeeping`() {
    val playerId = player(Vec3L(0, 0, 0))
    tick(2f)

    world.destroy(spawnedAt.keys.first())
    world.tick(DT)
    tick(0.5f)

    move(playerId, FAR_AWAY)
    tick(config.respawnDelaySeconds + config.unloadDelaySeconds + 1f)

    assertEquals(0, sut.pendingRespawnCount, "a killed site's stamp outlived the respawn delay")
  }

  private fun player(at: Vec3L): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, SimulationAnchor())
    }
  }

  private fun move(id: EntityId, to: Vec3L) {
    val position = world.getOrThrow(id, Position::class)
    position.x = to.x
    position.y = to.y
    position.z = to.z
    world.tick(DT)
  }

  private fun tick(seconds: Float) {
    repeat((seconds / DT).toInt()) { world.tick(DT) }
  }

  private companion object {
    /** Far enough that not one cell of the origin's neighbourhood is still in range. */
    val FAR_AWAY = Vec3L(50_000, 50_000, 0)

    const val SEED = 11_753_242L
    const val SPACING = 30L
    const val DT = 1f / 20f

    /** One interval plus the schedule's offset, and half a tick against rounding: exactly one pass. */
    const val FIRST_PASS_SECONDS = 0.25f + 0.05f + DT / 2f
  }
}
