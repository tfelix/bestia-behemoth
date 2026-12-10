package net.bestia.zone.webclient.query

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.auction.AuctionService
import net.bestia.zone.blackboard.BestiaEntities
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.util.AccountId
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals

/** The app trades only through a bestia that stands at an auction house. */
class AuctionCommandsTest {

  private val owned = mockk<OwnedMasters> { every { find(ACCOUNT, MASTER) } returns mockk<Master>() }
  private val auctions = mockk<AuctionService>(relaxed = true)
  private val bestias = mockk<BestiaEntities> { every { liveEntityOf(BESTIA) } returns null }

  /** Runs IO work at once, as if the account's inbox had nothing else queued. */
  private val inbox = object : AccountTaskExecutor {
    override fun onTick(accountId: AccountId, task: World.() -> Unit): CompletableFuture<Unit> {
      error("app auctions run on the IO lane")
    }

    override fun onIo(accountId: AccountId, task: () -> Unit): CompletableFuture<Unit> =
      CompletableFuture.completedFuture(task())
  }

  private val commands = AuctionCommands(owned, auctions, mockk(), mockk(), bestias, mockk(), mockk(), mockk(), inbox)

  @Test
  fun `a bestia that is not at an auction house buys nothing`() {
    val reply = commands.act("c", ACCOUNT, ZoneQuery.AuctionAct(MASTER, BESTIA, "BUY", listingId = 4))

    assertEquals(ZoneAnswer.AuctionDone("BESTIA_NOT_AT_AN_AUCTION_HOUSE"), reply.answer)
    verify(exactly = 0) { auctions.buy(any<AuctionService.Visit>(), any()) }
  }

  private companion object {
    const val ACCOUNT = 1L
    const val MASTER = 2L
    const val BESTIA = 3L
  }
}
