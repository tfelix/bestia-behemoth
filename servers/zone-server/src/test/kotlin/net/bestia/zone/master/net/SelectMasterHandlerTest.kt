package net.bestia.zone.master.net

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.master.MasterEntitySpawner
import net.bestia.zone.master.MasterOnAnotherNode
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

/** The client names the master, so nothing may wait on that master before it is known to be the client's. */
class SelectMasterHandlerTest {

  private val masters = mockk<MasterRepository>()
  private val jobs = mockk<AsyncJobExecutor>(relaxed = true)
  private val elsewhere = mockk<MasterOnAnotherNode> { every { playThere(any(), any()) } returns false }
  private val spawner = mockk<MasterEntitySpawner> { every { spawnMaster(any(), any()) } returns null }

  private val sut = SelectMasterHandler(
    masterEntitySpawner = spawner,
    masterOnAnotherNode = elsewhere,
    connectionInfoService = ConnectionInfoService(),
    world = mockk(),
    weatherPublisher = mockk(),
    equipmentRevalidationService = mockk(),
    ownedBestiaSpawnService = mockk(),
    ownedBestiasPublisher = mockk(),
    asyncJobExecutor = jobs,
    awayReports = mockk(),
    outMessageProcessor = mockk(),
    masterRepository = masters,
  )

  @Test
  fun `a master of another account is refused without waiting for its writes`() {
    every { masters.existsByIdAndAccountId(MASTER, ACCOUNT) } returns false

    assertTrue(sut.handle(SelectMasterCMSG(ACCOUNT, MASTER)))

    verify(exactly = 0) { jobs.awaitPending(any(), any()) }
    verify(exactly = 0) { elsewhere.playThere(any(), any()) }
    verify(exactly = 0) { spawner.spawnMaster(any(), any()) }
  }

  @Test
  fun `the account's own master is loaded once its writes are through`() {
    every { masters.existsByIdAndAccountId(MASTER, ACCOUNT) } returns true

    sut.handle(SelectMasterCMSG(ACCOUNT, MASTER))

    verifyOrder {
      jobs.awaitPending(MASTER, any())
      spawner.spawnMaster(ACCOUNT, MASTER)
    }
  }

  private companion object {
    const val ACCOUNT = 1L
    const val MASTER = 9L
  }
}
