package net.bestia.zone.companion.query

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.blackboard.BestiaEntities
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.postal.parcel.ParcelService
import net.bestia.zone.util.AccountId
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals

/** The app acts only through a bestia that stands at a post office; the master's bag is never there. */
class PostOfficeCommandsTest {

  private val owned = mockk<OwnedMasters> { every { find(ACCOUNT, MASTER) } returns mockk<Master>() }
  private val parcels = mockk<ParcelService>(relaxed = true)
  private val bestias = mockk<BestiaEntities> { every { liveEntityOf(BESTIA) } returns null }

  /** Runs IO work at once, as if the account's inbox had nothing else queued. */
  private val inbox = object : AccountTaskExecutor {
    override fun onTick(accountId: AccountId, task: World.() -> Unit): CompletableFuture<Unit> {
      error("app post office runs on the IO lane")
    }

    override fun onIo(accountId: AccountId, task: () -> Unit): CompletableFuture<Unit> =
      CompletableFuture.completedFuture(task())
  }

  private val commands = PostOfficeCommands(owned, parcels, mockk(), mockk(), bestias, mockk(), mockk(), inbox)

  @Test
  fun `a bestia that is not at a post office collects nothing`() {
    val reply = commands.collect("c", ACCOUNT, ZoneQuery.CollectParcel(MASTER, BESTIA, parcelId = 4, slotIds = emptyList()))

    assertEquals(ZoneAnswer.PostalDone("BESTIA_NOT_AT_A_POST_OFFICE"), reply.answer)
    verify(exactly = 0) { parcels.collect(any(), any(), any(), any(), any()) }
  }

  private companion object {
    const val ACCOUNT = 1L
    const val MASTER = 2L
    const val BESTIA = 3L
  }
}
