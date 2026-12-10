package net.bestia.zone.cluster

import io.mockk.mockk
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.SnowflakeEntityIdGenerator
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ecs.GroundItemIntegrity
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.EntityPersister
import net.bestia.zone.persistence.EntitySnapshot
import net.bestia.zone.persistence.EntityWriteBehind
import net.bestia.zone.persistence.PersistedEntityRepository
import net.bestia.zone.spawn.BestiaEntitySpawner
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Against the real persisters and database, in a world of its own that no tick moves. */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class CellLoadTest {

  @Autowired
  private lateinit var persisters: List<EntityPersister>

  /** Without the loaders of places: they index into the running zone, which other tests share. */
  private val sut by lazy { CellLoad(persisters, emptyList()) }

  @Autowired
  private lateinit var writeBehind: EntityWriteBehind

  @Autowired
  private lateinit var jobs: AsyncJobExecutor

  @Autowired
  private lateinit var worldCells: WorldCells

  @Autowired
  private lateinit var bestiaEntitySpawner: BestiaEntitySpawner

  @Autowired
  private lateinit var lootItemEntitySpawner: LootItemEntitySpawner

  @Autowired
  private lateinit var persistedEntityRepository: PersistedEntityRepository

  private val world = EcsWorld(idGenerator = SnowflakeEntityIdGenerator(), systems = emptyList())

  @BeforeEach
  fun clean() {
    persistedEntityRepository.deleteAll()
  }

  @Test
  fun `a cell that is unloaded and loaded again holds what it held`() {
    val cell = CellSet.Of(setOf(worldCells.of(HERE)))
    val mob = bestiaEntitySpawner.spawnMob(world, bestiaId = BLOB_BESTIA_ID, pos = HERE)
    world.modify(mob) { id -> getOrThrow(id, Health::class).current = 3 }
    val item = lootItemEntitySpawner.spawnLootItem(world, itemId = 1L, amount = 3, pos = HERE)
    world.modify(item) { id -> getOrThrow(id, GroundItemIntegrity::class).lost = 7 }
    val neighbour = bestiaEntitySpawner.spawnMob(world, bestiaId = BLOB_BESTIA_ID, pos = NEXT_CELL)

    world.read { unload().unload(this, cell) }
    assertFalse(world.isAlive(mob))
    assertFalse(world.isAlive(item))
    jobs.awaitPending(EntitySnapshot.SHARED_WRITE_KEY)

    val read = sut.read(cell)
    // Inside the lease the tick holds: a database statement in here fails the test.
    world.read { read.into(this) }

    assertTrue(world.isAlive(neighbour))
    world.read {
      assertEquals(HERE, getOrThrow(mob, Position::class).toVec3L())
      assertEquals(3, getOrThrow(mob, Health::class).current)
      assertEquals(7, getOrThrow(item, GroundItemIntegrity::class).lost)
    }
  }

  @Test
  fun `loading a cell brings nothing of its neighbour`() {
    val mob = bestiaEntitySpawner.spawnMob(world, bestiaId = BLOB_BESTIA_ID, pos = HERE)
    world.read { unload().unload(this, CellSet.Of(setOf(worldCells.of(HERE)))) }
    jobs.awaitPending(EntitySnapshot.SHARED_WRITE_KEY)

    val read = sut.read(CellSet.Of(setOf(worldCells.of(NEXT_CELL))))
    world.read { read.into(this) }

    assertFalse(world.isAlive(mob))
  }

  /** Without the stores of state at a place: those are the running zone's, and other tests share it. */
  private fun unload(): CellUnload {
    return CellUnload(writeBehind, worldCells, emptyList(), mockk(relaxed = true), emptyList())
  }

  private companion object {
    const val BLOB_BESTIA_ID = 1L
    val HERE = Vec3L(11, 22, 3)
    val NEXT_CELL = Vec3L(11 + 2048, 22, 3)
  }
}
