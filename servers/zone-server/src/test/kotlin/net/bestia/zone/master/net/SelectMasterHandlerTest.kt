package net.bestia.zone.master.net

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.master.MasterEntry
import net.bestia.zone.master.MasterOnAnotherNode
import net.bestia.zone.session.ConnectionInfoService
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

/** The client names the master, so nothing may wait on that master before it is known to be the client's. */
class SelectMasterHandlerTest {

  private val masters = mockk<MasterRepository>()
  private val elsewhere = mockk<MasterOnAnotherNode> { every { playThere(any(), any()) } returns false }
  private val entry = mockk<MasterEntry> { every { enter(any(), any()) } returns null }

  private val sut = SelectMasterHandler(
    masterEntry = entry,
    masterOnAnotherNode = elsewhere,
    connectionInfoService = ConnectionInfoService(),
    world = mockk(),
    weatherPublisher = mockk(),
    equipmentRevalidationService = mockk(),
    ownedBestiaSpawnService = mockk(),
    ownedBestiasPublisher = mockk(),
    awayReports = mockk(),
    outMessageProcessor = mockk(),
    masterRepository = masters,
  )

  @Test
  fun `a master of another account is refused without waiting for its writes`() {
    every { masters.existsByIdAndAccountId(MASTER, ACCOUNT) } returns false

    assertTrue(sut.handle(SelectMasterCMSG(ACCOUNT, MASTER)))

    verify(exactly = 0) { elsewhere.playThere(any(), any()) }
    verify(exactly = 0) { entry.enter(any(), any()) }
  }

  @Test
  fun `the account's own master enters here once no other node plays it`() {
    every { masters.existsByIdAndAccountId(MASTER, ACCOUNT) } returns true

    sut.handle(SelectMasterCMSG(ACCOUNT, MASTER))

    verifyOrder {
      elsewhere.playThere(ACCOUNT, MASTER)
      entry.enter(ACCOUNT, MASTER)
    }
  }

  private companion object {
    const val ACCOUNT = 1L
    const val MASTER = 9L
  }
}
