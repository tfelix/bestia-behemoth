package net.bestia.zone.cluster

import io.mockk.every
import io.mockk.verifyOrder
import net.bestia.zone.world.stream.ChunkEditJournal
import io.mockk.mockk
import net.bestia.zone.persistence.EntityWriteBehind
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.SnowflakeEntityIdGenerator
import net.bestia.zone.ecs.core.getOrThrow
import net.bestia.zone.ecs.core.modify
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.CellStore
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.EntitySnapshot
import net.bestia.zone.persistence.PersistedEntityDeletionQueue
import net.bestia.zone.persistence.PersistedEntityRepository
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.spawn.persistence.MobEntityPersister
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Against the real persister and database, on its own world so the running tick does not move the mobs. */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class CellUnloadTest {

  @Autowired
  private lateinit var sut: CellUnload

  @Autowired
  private lateinit var spawner: BestiaEntitySpawner

  @Autowired
  private lateinit var mobs: MobEntityPersister

  @Autowired
  private lateinit var rows: PersistedEntityRepository

  @Autowired
  private lateinit var jobs: AsyncJobExecutor

  @Autowired
  private lateinit var deletions: PersistedEntityDeletionQueue

  @Autowired
  private lateinit var worldCells: WorldCells

  @Autowired
  private lateinit var writeBehind: EntityWriteBehind

  private val world = EcsWorld(idGenerator = SnowflakeEntityIdGenerator(), systems = emptyList())

  @BeforeEach
  fun clean() {
    rows.deleteAll()
  }

  @Test
  fun `an unloaded cell comes back from the database as it left, and its neighbour never left`() {
    val leaving = spawner.spawnMob(world, bestiaId = BLOB_BESTIA_ID, pos = HERE)
    val staying = spawner.spawnMob(world, bestiaId = BLOB_BESTIA_ID, pos = NEXT_CELL)
    world.modify(leaving) { id -> getOrThrow(id, Health::class).current = 3 }
    val cell = CellSet.Of(setOf(worldCells.of(HERE)))

    val result = world.read { sut.unload(this, cell) }

    assertEquals(CellUnload.Result(saved = 1, evicted = 1, played = 0), result)
    assertFalse(world.isAlive(leaving))
    assertTrue(world.isAlive(staying))

    jobs.awaitPending(EntitySnapshot.SHARED_WRITE_KEY)
    mobs.load(world, cell)

    world.read {
      assertEquals(HERE, getOrThrow(leaving, Position::class).toVec3L())
      assertEquals(3, getOrThrow(leaving, Health::class).current)
    }
  }

  @Test
  fun `unloading deletes no saved row, the entity lives on`() {
    val leaving = spawner.spawnMob(world, bestiaId = BLOB_BESTIA_ID, pos = HERE)

    world.read { sut.unload(this, CellSet.Of(setOf(worldCells.of(HERE)))) }
    jobs.awaitPending(EntitySnapshot.SHARED_WRITE_KEY)

    assertEquals(emptyList(), deletions.drainAll().filter { it == leaving })
    assertEquals(1, rows.findAllByEntityIdIn(listOf(leaving)).size)
  }

  @Test
  fun `a player's entity stays, it changes nodes by handoff`() {
    val played = spawner.spawnMob(world, bestiaId = BLOB_BESTIA_ID, pos = HERE)
    world.modify(played) { id -> add(id, Account(7L)) }

    val result = world.read { sut.unload(this, CellSet.Of(setOf(worldCells.of(HERE)))) }

    assertEquals(CellUnload.Result(saved = 0, evicted = 0, played = 1), result)
    assertTrue(world.isAlive(played))
  }

  @Test
  fun `the stores of state at a place forget the cell, then its terrain edits are saved`() {
    val store = mockk<CellStore>(relaxed = true)
    val cell = CellSet.Of(setOf(worldCells.of(HERE)))

    val terrainEdits = mockk<ChunkEditJournal>(relaxed = true)

    world.read { CellUnload(writeBehind, worldCells, listOf(store), terrainEdits, emptyList()).unload(this, cell) }

    // In this order: a store may still write terrain, as held water does when it is let go.
    verifyOrder {
      store.unload(cell)
      terrainEdits.flushDirty()
    }
  }

  @Test
  fun `a resident without a position leaves the world with the cell`() {
    val den = world.createEntity { }
    val residents = mockk<CellResidents> { every { takeOut(any(), any()) } returns listOf(den) }
    val sut = CellUnload(writeBehind, worldCells, emptyList(), mockk(relaxed = true), listOf(residents))

    val result = world.read { sut.unload(this, CellSet.Of(setOf(worldCells.of(HERE)))) }

    assertEquals(1, result.evicted)
    assertFalse(world.isAlive(den))
  }

  private companion object {
    // Seeded from mob/blob.yml by the mob importer in the test profile.
    const val BLOB_BESTIA_ID = 1L

    val HERE = Vec3L(11, 22, 3)

    /** One cell is 64 chunks of 32 m. */
    val NEXT_CELL = Vec3L(64 * 32 + 11, 22, 3)
  }
}
