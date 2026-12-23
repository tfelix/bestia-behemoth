package net.bestia.zone.master

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.EntityWriteBehind
import net.bestia.zone.persistence.PersistAndRemove
import net.bestia.zone.persistence.PersistAndRemoveSystem
import net.bestia.zone.session.ConnectionInfoService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class MasterEntryTest {

  private val jobs = AsyncJobExecutor(workerCount = 1)

  @Volatile
  private var stored = Save.EARLIER

  private val writeBehind = mockk<EntityWriteBehind>(relaxed = true) {
    every { persist(any(), any(), any(), any(), any()) } answers {
      jobs.submit(MASTER) {
        Thread.sleep(WRITE_MILLIS)
        stored = Save.LAST
      }
    }
  }
  private val world = testWorld(systems = listOf(PersistAndRemoveSystem(writeBehind)))
  private val live = world.createEntity { id -> add(id, PersistAndRemove) }

  private val masters = mockk<MasterRepository> {
    every { findById(MASTER) } returns Optional.of(
      mockk {
        every { entityId } returns live
        every { account.id } returns ACCOUNT
      }
    )
  }
  private val memberships = mockk<FreshMemberships> { every { of(MASTER) } returns mockk(relaxed = true) }
  private val sessions = ConnectionInfoService()

  private var loaded: Save? = null
  private val spawner = mockk<MasterEntitySpawner> {
    every { spawnMaster(ACCOUNT, MASTER) } answers {
      loaded = stored
      live
    }
  }

  @AfterEach
  fun stop() {
    jobs.shutdown()
  }

  @Test
  fun `a master that leaves while it is selected is loaded from its last save`() {
    every { memberships.of(MASTER) } answers {
      world.tick(0.05f)
      mockk(relaxed = true)
    }

    entryWith(jobs).enter(ACCOUNT, MASTER)

    assertEquals(Save.LAST, loaded)
  }

  @Test
  fun `a master still on its way out is picked up as it stands`() {
    val entered = entryWith(jobs).enter(ACCOUNT, MASTER)

    assertEquals(live, entered)
    assertFalse(world.has(live, PersistAndRemove::class))
    assertEquals(live, sessions.getSelectedMasterEntityId(ACCOUNT))
    verify(exactly = 0) { spawner.spawnMaster(any(), any()) }
  }

  @Test
  fun `a master is not loaded while its last save may still be on its way`() {
    world.tick(0.05f)
    val slowJobs = mockk<AsyncJobExecutor> { every { awaitPending(MASTER, any()) } returns false }

    assertFailsWith<IllegalStateException> { entryWith(slowJobs).enter(ACCOUNT, MASTER) }

    verify(exactly = 0) { spawner.spawnMaster(any(), any()) }
  }

  private fun entryWith(jobs: AsyncJobExecutor): MasterEntry {
    return MasterEntry(world, masters, memberships, sessions, jobs, spawner)
  }

  private enum class Save { EARLIER, LAST }

  private companion object {
    const val ACCOUNT = 7L
    const val MASTER = 3L

    /** Long enough that a load that does not wait reads the earlier save. */
    const val WRITE_MILLIS = 100L
  }
}
