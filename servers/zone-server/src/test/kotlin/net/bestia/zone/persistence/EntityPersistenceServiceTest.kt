package net.bestia.zone.persistence

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

class EntityPersistenceServiceTest {

  private val saved = mutableListOf<EntityId>()
  private val writeBehind = mockk<EntityWriteBehind>(relaxed = true).also {
    every { it.persist(any(), any(), any(), any(), any()) } answers { saved.addAll(secondArg<Collection<EntityId>>()) }
  }
  private val deletionQueue = PersistedEntityDeletionQueue()
  private var queueFull = false
  private val executor = mockk<AsyncJobExecutor>(relaxed = true).also {
    every { it.trySubmit(any(), any()) } answers {
      if (!queueFull) secondArg<() -> Unit>().invoke()
      !queueFull
    }
  }
  private val rows = mockk<PersistedEntityRepository>(relaxed = true)

  private var now = 0L
  private val firstSaves = FirstSaves { now }

  private val sut = EntityPersistenceService(
    writeBehind = writeBehind,
    asyncJobExecutor = executor,
    deletionQueue = deletionQueue,
    persistedEntityRepository = rows,
    statusEffectPersistenceService = mockk(relaxed = true),
    firstSaves = firstSaves,
  )

  @Test
  fun `one interval saves every persistent entity exactly once, a slice per sweep`() {
    val world = testWorld()
    val persistent = (1..50).map { world.createEntity { id -> add(id, Persistent) } }
    world.createEntity { }

    repeat(SWEEPS) { sweep -> sut.syncDue(world, sweep.toLong(), SWEEPS.toLong()) }

    assertEquals(persistent.sorted(), saved.sorted())
  }

  @Test
  fun `a new entity does not wait for its turn, and one that is gone by then is left out`() {
    val world = testWorld()
    val fresh = world.createEntity { id -> add(id, Persistent) }
    firstSaves.expect(fresh)
    firstSaves.expect(GONE)
    now = TimeUnit.SECONDS.toNanos(FirstSaves.DELAY_SECONDS)

    // Two sweeps of a long interval: its turn can be at most one of them.
    repeat(2) { sweep -> sut.syncDue(world, sweep.toLong(), sweepsPerInterval = 1_000_000) }

    assertEquals(listOf(fresh), saved)
  }

  @Test
  fun `the periodic save only writes what changed`() {
    val world = testWorld()
    world.createEntity { id -> add(id, Persistent) }

    sut.syncDue(world, sweep = 0, sweepsPerInterval = 1)

    verify { writeBehind.persist(world, any(), any(), onlyChanged = true, isRepeated = true) }
  }

  @Test
  fun `the save at shutdown is the last one, so nothing may refuse it`() {
    val world = testWorld()
    world.createEntity { id -> add(id, Persistent) }

    sut.syncAll(world)

    verify { writeBehind.persist(world, any(), any(), onlyChanged = true, isRepeated = false) }
  }

  @Test
  fun `a removed entity is forgotten as its row is pruned`() {
    deletionQueue.enqueue(REMOVED)

    sut.syncAll(testWorld())

    verify { writeBehind.forget(listOf(REMOVED)) }
  }

  @Test
  fun `rows whose delete the executor dropped are queued again`() {
    queueFull = true
    deletionQueue.enqueue(REMOVED)

    sut.syncAll(testWorld())

    assertEquals(1, deletionQueue.pending, "the id waits for the next sweep, or its rows would stay for good")
  }

  @Test
  fun `rows whose delete failed are queued again`() {
    every { rows.findAllByEntityIdIn(any()) } throws IllegalStateException("database is away")
    deletionQueue.enqueue(REMOVED)

    sut.syncAll(testWorld())

    assertEquals(1, deletionQueue.pending, "a row left behind comes back as an entity at the next boot")
  }

  @Test
  fun `rows queued for deletion are no longer waiting`() {
    deletionQueue.enqueue(REMOVED)
    assertEquals(1, deletionQueue.pending)

    sut.syncAll(testWorld())

    assertEquals(0, deletionQueue.pending)
  }

  private companion object {
    const val SWEEPS = 9
    const val REMOVED = 77L
    const val GONE = 78L
  }
}
