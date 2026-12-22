package net.bestia.zone.spawn.ecs

import net.bestia.zone.battle.ecs.status.InCombat
import net.bestia.zone.world.anchor.DistantAnchors
import net.bestia.zone.cluster.OwnedCells
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.PersistedEntityDeletionQueue
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.mana.ManaTier
import net.bestia.zone.world.mana.ManaTiers
import net.bestia.zone.world.anchor.SimulationAnchor
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Ticks are paced at a realistic `dt`, never in one coarse step.
 *
 * `Schedule.EverySeconds` accumulates the tick delta and subtracts one period when it fires, which is only
 * equivalent to "elapsed since last run" while a single tick is shorter than the period. A test that ticked
 * at 1 s against a 0.25 s schedule would drive the system's own clock several times faster than simulated
 * time and would be asserting the scheduler's arithmetic rather than the unload delay.
 */
class SpawnerSystemTest {

  private val bestiaSpawner: BestiaEntitySpawner = mockk()
  private val cellIndex = SpawnerCellIndex()
  private val deletionQueue = PersistedEntityDeletionQueue()
  private var now = NOON
  private val clock: BestiaClock = mockk { every { now() } answers { now } }
  private val manaTiers: ManaTiers = mockk { every { tierAt(any()) } returns ManaTier.CALM }
  private val distant = DistantAnchors()

  /** The ground east of the line belongs to another node. No line: this node owns everything. */
  private var borderAtX: Long? = null
  private val owned = mockk<OwnedCells> {
    every { owns(any<Vec3L>()) } answers { borderAtX?.let { firstArg<Vec3L>().x < it } ?: true }
    every { ownsTheWholeWorld() } answers { borderAtX == null }
  }
  private val system =
    SpawnerSystem(bestiaSpawner, cellIndex, deletionQueue, clock, manaTiers = manaTiers, distant = distant, owned = owned)
  private val world = testWorld(systems = listOf(system))

  /** Every mob the mocked spawner has produced, in order, so a test can tell a survivor from a replacement. */
  private val spawned = mutableListOf<EntityId>()

  init {
    every { bestiaSpawner.spawnMob(any(), any<Long>(), any(), any(), any(), any()) } answers {
      world.createEntity { }.also { spawned.add(it) }
    }
  }

  private val tickRate = 20
  private val dt = 1f / tickRate

  private fun tick(seconds: Float) = repeat((seconds * tickRate).toInt()) { world.tick(dt) }

  /** A den and the entity that carries it, so a test can name the den itself and not only its component. */
  private data class PlacedDen(val id: EntityId, val spawner: Spawner)

  private fun identity(featureId: Long = 1L) =
    DenIdentity(featureId = featureId, worldId = WORLD_ID, worldVersion = WORLD_VERSION)

  private fun placeDen(
    position: Vec3L,
    pack: Int = 3,
    activationRange: Int = 100,
    featureId: Long = 1L,
    nightOnly: Boolean = false,
    respawnSeconds: ClosedFloatingPointRange<Float>? = null,
  ): PlacedDen {
    val spawner = Spawner(
      identity = identity(featureId),
      bestiaId = 7L,
      maxSpawnCount = pack,
      position = position,
      range = 10,
      activationRange = activationRange,
      nightOnly = nightOnly,
      respawnSeconds = respawnSeconds,
    )
    val id = world.createEntity { it -> world.add(it, spawner) }
    cellIndex.add(id, position)
    return PlacedDen(id, spawner)
  }

  /** A creature the den already had when the process started, as `DenPackRestoreService` would leave it. */
  private fun seedRehydratedPack(den: PlacedDen, count: Int): List<EntityId> {
    val members = (1..count).map { world.createEntity { } }
    den.spawner.spawnedEntities.addAll(members)
    system.adoptRehydratedPack(den.id)
    return members
  }

  private fun placePlayer(position: Vec3L): Position {
    val pos = Position.fromVec3(position)
    world.createEntity { id ->
      world.add(id, pos)
      world.add(id, SimulationAnchor())
    }
    return pos
  }

  private fun moveTo(player: Position, position: Vec3L) {
    player.x = position.x
    player.y = position.y
    player.z = position.z
  }

  private fun livingPackOf(den: Spawner) = den.spawnedEntities.filter { world.isAlive(it) }

  @Test
  fun `a den with a respawn time brings a lost creature back only after it`() {
    val den = placeDen(Vec3L(0, 0, 0), pack = 1, respawnSeconds = 10f..10f).spawner
    placePlayer(Vec3L(50, 0, 0))
    tick(1f)
    world.destroy(spawned.single())

    tick(9f)
    assertTrue(livingPackOf(den).isEmpty(), "still waiting")

    tick(1.5f)
    assertEquals(1, livingPackOf(den).size)
    assertEquals(2, spawned.size)
  }

  @Test
  fun `a player of another node wakes a den like one of this node`() {
    val den = placeDen(Vec3L(0, 0, 0)).spawner
    distant.replace(nodeId = 32, positions = listOf(Vec3L(50, 0, 0)))

    tick(1f)

    assertEquals(3, livingPackOf(den).size)
  }

  @Test
  fun `a den at a border raises its creatures on its own node's ground only`() {
    borderAtX = 0L
    placeDen(Vec3L(0, 0, 0), pack = 20)
    placePlayer(Vec3L(-50, 0, 0))
    val places = mutableListOf<Vec3L>()
    every { bestiaSpawner.spawnMob(any(), any<Long>(), capture(places), any(), any(), any()) } answers {
      world.createEntity { }.also { spawned.add(it) }
    }

    tick(10f)

    assertTrue(places.isNotEmpty())
    assertTrue(places.all { it.x < 0 }, "none across the border: $places")
  }

  @Test
  fun `a den whose creature is still fighting keeps its pack until the fight is over`() {
    val den = placeDen(Vec3L(0, 0, 0)).spawner
    val player = placePlayer(Vec3L(50, 0, 0))
    tick(1f)
    val pack = livingPackOf(den)
    world.add(pack.first(), InCombat())

    moveTo(player, Vec3L(5_000, 0, 0))
    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS * 2)
    assertEquals(pack, livingPackOf(den))

    world.remove(pack.first(), InCombat::class)
    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS + 1f)
    assertTrue(livingPackOf(den).isEmpty())
  }

  private fun denCreatureFromElsewhere(at: Vec3L, featureId: Long): EntityId {
    return world.createEntity { id ->
      world.add(id, Position.fromVec3(at))
      world.add(id, DenMember(identity(featureId)))
    }
  }

  @Test
  fun `a den creature that came over the border goes when no player is near it for a while`() {
    borderAtX = 10_000L
    val stray = denCreatureFromElsewhere(Vec3L(0, 0, 0), featureId = 99L)
    val player = placePlayer(Vec3L(50, 0, 0))

    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS + 10f)
    assertTrue(world.isAlive(stray), "a player is near")

    moveTo(player, Vec3L(5_000, 0, 0))
    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS + 10f)

    assertFalse(world.isAlive(stray))
  }

  @Test
  fun `a den creature that comes home takes a free place in its den`() {
    borderAtX = 10_000L
    val den = placeDen(Vec3L(0, 0, 0), pack = 1, respawnSeconds = 600f..600f).spawner
    placePlayer(Vec3L(50, 0, 0))
    tick(1f)
    world.destroy(spawned.single())
    val home = denCreatureFromElsewhere(Vec3L(5, 0, 0), featureId = 1L)

    tick(10f)

    assertEquals(setOf(home), den.spawnedEntities.toSet())
  }

  @Test
  fun `a node alone leaves a den creature no den counts where it is`() {
    val unlisted = denCreatureFromElsewhere(Vec3L(0, 0, 0), featureId = 99L)

    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS + 10f)

    assertTrue(world.isAlive(unlisted))
  }

  @Test
  fun `a den with no player near it never spawns anything`() {
    val den = placeDen(Vec3L(100_000, 100_000, 0)).spawner
    placePlayer(Vec3L(0, 0, 0))

    tick(5f)

    assertTrue(den.spawnedEntities.isEmpty())
    verify(exactly = 0) { bestiaSpawner.spawnMob(any(), any<Long>(), any(), any(), any(), any()) }
  }

  @Test
  fun `a player inside the activation range stocks the den to its pack size`() {
    val den = placeDen(Vec3L(0, 0, 0), pack = 3).spawner
    placePlayer(Vec3L(50, 0, 0))

    tick(5f)

    assertEquals(3, den.spawnedEntities.size)
    assertEquals(3, livingPackOf(den).size)
  }

  @Test
  fun `a night-only den stocks at night and its pack fades out after dawn`() {
    val den = placeDen(Vec3L(0, 0, 0), pack = 2, nightOnly = true).spawner
    placePlayer(Vec3L(50, 0, 0))

    tick(5f)
    assertTrue(den.spawnedEntities.isEmpty(), "stocked by day")

    now = MIDNIGHT
    tick(5f)
    assertEquals(2, livingPackOf(den).size)

    now = NOON
    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS + 5f)
    assertTrue(livingPackOf(den).isEmpty(), "the pack outlived the dawn")
  }

  @Test
  fun `a den far below a player is still activated`() {
    // Activation is horizontal on purpose: a den in a gallery under a player's feet is well inside the range
    // that matters. This is what a cube-shaped broad phase would have got wrong, and why the cell key has no
    // z axis at all.
    val den = placeDen(Vec3L(0, 0, -300), pack = 1).spawner
    placePlayer(Vec3L(20, 0, 0))

    tick(2f)

    assertEquals(1, den.spawnedEntities.size)
  }

  @Test
  fun `the pack survives a brief absence and is not rebuilt when the player returns`() {
    val den = placeDen(Vec3L(0, 0, 0), pack = 2).spawner
    val player = placePlayer(Vec3L(50, 0, 0))
    tick(5f)
    val original = den.spawnedEntities.toList()
    assertEquals(2, original.size)

    moveTo(player, Vec3L(50_000, 0, 0))
    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS / 2)

    assertEquals(original.toSet(), livingPackOf(den).toSet(), "the pack was torn down inside the unload delay")

    moveTo(player, Vec3L(50, 0, 0))
    tick(5f)

    // The same creatures, not replacements: this is the whole reason the delay exists. Stepping out of a camp
    // and back must not reset the creatures in it - including their damage, their aggro and where they stand.
    assertEquals(original.toSet(), livingPackOf(den).toSet())
    verify(exactly = 2) { bestiaSpawner.spawnMob(any(), any<Long>(), any(), any(), any(), any()) }
  }

  @Test
  fun `the pack is despawned once the den has been idle for the whole delay, and is not restocked`() {
    val den = placeDen(Vec3L(0, 0, 0), pack = 2).spawner
    val player = placePlayer(Vec3L(50, 0, 0))
    tick(5f)
    val original = den.spawnedEntities.toList()

    moveTo(player, Vec3L(50_000, 0, 0))
    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS + 5f)

    assertTrue(den.spawnedEntities.isEmpty(), "spawnedEntities must be cleared so the den restocks fresh")
    original.forEach { assertFalse(world.isAlive(it), "entity $it survived the despawn") }

    // Long past expiry the den must stay quiet. A den that stayed in `stocked` would keep being handed to
    // spawnMissingEntities, and one whose idle stamp was refreshed every pass would never have expired at all.
    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS * 2)

    assertTrue(den.spawnedEntities.isEmpty())
    verify(exactly = 2) { bestiaSpawner.spawnMob(any(), any<Long>(), any(), any(), any(), any()) }
  }

  @Test
  fun `a den in range of two players stays stocked when only one of them leaves`() {
    val den = placeDen(Vec3L(0, 0, 0), pack = 2).spawner
    val leaving = placePlayer(Vec3L(50, 0, 0))
    placePlayer(Vec3L(0, 50, 0))
    tick(5f)
    val original = den.spawnedEntities.toList()
    assertEquals(2, original.size)

    moveTo(leaving, Vec3L(50_000, 0, 0))
    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS + 5f)

    assertEquals(original.toSet(), livingPackOf(den).toSet(), "the den went quiet while a player was still in it")
  }

  @Test
  fun `a dead pack member is replaced while the den is stocked`() {
    val den = placeDen(Vec3L(0, 0, 0), pack = 2).spawner
    placePlayer(Vec3L(50, 0, 0))
    tick(5f)
    val casualty = den.spawnedEntities.first()

    world.destroy(casualty)
    tick(5f)

    assertEquals(2, livingPackOf(den).size)
    assertFalse(casualty in den.spawnedEntities, "the dead member was never pruned from the den's set")
  }

  @Test
  fun `a despawned pack has its persisted rows queued for deletion`() {
    // The regression for the leak this whole area was built around: a creature rehydrated from a saved pack
    // has a row, so destroying it without telling the queue leaves it to be rehydrated at the next boot as a
    // creature the den has already forgotten - on top of the fresh pack the den then makes.
    val den = placeDen(Vec3L(0, 0, 0), pack = 2).spawner
    val player = placePlayer(Vec3L(50, 0, 0))
    tick(5f)
    val original = den.spawnedEntities.toSet()
    assertEquals(2, original.size)

    moveTo(player, Vec3L(50_000, 0, 0))
    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS + 5f)

    assertEquals(original, deletionQueue.drainAll().toSet())
  }

  @Test
  fun `a rehydrated den is torn down by the ordinary unload delay`() {
    // A den restored at boot has a live pack and nobody near it, so it never reaches the broad phase. Without
    // `adoptRehydratedPack` it would sit outside every set the system keeps and its creatures would outlive
    // every restart - which is exactly the leak, wearing a different hat.
    val den = placeDen(Vec3L(0, 0, 0), pack = 3)
    val restored = seedRehydratedPack(den, 2)

    tick(SpawnerSystem.UNLOAD_DELAY_SECONDS + 5f)

    assertTrue(den.spawner.spawnedEntities.isEmpty())
    restored.forEach { assertFalse(world.isAlive(it), "restored creature $it outlived its den") }
    assertEquals(restored.toSet(), deletionQueue.drainAll().toSet())
  }

  @Test
  fun `a rehydrated full pack is not restocked when a player arrives`() {
    // The headline property in miniature: the den already has its creatures, so it must not make more.
    val den = placeDen(Vec3L(0, 0, 0), pack = 3)
    seedRehydratedPack(den, 3)
    placePlayer(Vec3L(50, 0, 0))

    tick(5f)

    assertEquals(3, den.spawner.spawnedEntities.size)
    verify(exactly = 0) { bestiaSpawner.spawnMob(any(), any<Long>(), any(), any(), any(), any()) }
  }

  @Test
  fun `a rehydrated partial pack is topped up to exactly its size`() {
    val den = placeDen(Vec3L(0, 0, 0), pack = 3)
    seedRehydratedPack(den, 2)
    placePlayer(Vec3L(50, 0, 0))

    tick(5f)

    assertEquals(3, den.spawner.spawnedEntities.size)
    verify(exactly = 1) { bestiaSpawner.spawnMob(any(), any<Long>(), any(), any(), any(), any()) }
  }

  /** A den restocks when a player comes near, so a saved pack would only be rows to write. */
  @Test
  fun `a den's creatures are not saved`() {
    placeDen(Vec3L(0, 0, 0), pack = 1)
    placePlayer(Vec3L(50, 0, 0))

    tick(2f)

    verify { bestiaSpawner.spawnMob(any(), any<Long>(), any(), any(), any(), persistent = false) }
  }

  @Test
  fun `a den on ominous ground breeds mana-touched bestia`() {
    every { manaTiers.tierAt(any()) } returns ManaTier.OMINOUS
    placeDen(Vec3L(0, 0, 0), pack = 1)
    placePlayer(Vec3L(50, 0, 0))

    tick(2f)

    verify {
      bestiaSpawner.spawnMob(any(), any<Long>(), any(), any(), any(), any(), manaTier = ManaTier.OMINOUS)
    }
  }

  @Test
  fun `a den stamps its own identity on every creature it makes`() {
    // Without this the creature persists with no den reference and comes back owned by nothing.
    val den = placeDen(Vec3L(0, 0, 0), pack = 1, featureId = 4711L)
    placePlayer(Vec3L(50, 0, 0))

    tick(2f)

    verify {
      bestiaSpawner.spawnMob(any(), any<Long>(), any(), any(), DenMember(den.spawner.identity), any())
    }
  }

  private companion object {
    private const val WORLD_ID = 1L
    private const val WORLD_VERSION = 42L

    val NOON = BestiaDateTime(year = 1, month = 1, day = 1, hour = 12, minute = 0, second = 0)
    val MIDNIGHT = BestiaDateTime(year = 1, month = 1, day = 1, hour = 0, minute = 0, second = 0)
  }
}
