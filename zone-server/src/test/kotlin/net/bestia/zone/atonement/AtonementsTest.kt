package net.bestia.zone.atonement

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.account.persistence.PlayerBestia
import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.HonorFixture
import net.bestia.zone.honor.HonorLedger
import net.bestia.zone.honor.ecs.Honor
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.master.bestia.PlayerBestiaLoss
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.SMSG
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AtonementsTest {

  private val fixture = HonorFixture()
  private val world = fixture.world

  private val coins = mockk<CoinPayments>()
  private val loss = mockk<PlayerBestiaLoss>(relaxed = true)
  private val playerBestias = mockk<PlayerBestiaRepository>()
  private val out = mockk<OutMessageProcessor>(relaxed = true)

  private val atonements = Atonements(
    masters = fixture.masters,
    honor = fixture.service,
    coins = coins,
    loss = loss,
    playerBestias = playerBestias,
    out = out,
    // Runs every job on the calling thread and every tick hop against the test world.
    asyncJobs = mockk<AsyncJobExecutor>().also {
      every { it.submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() }
    },
    worldView = mockk<WorldView>().also {
      every { it.modify<Any?>(any(), any()) } answers { secondArg<World.(EntityId) -> Any?>().invoke(world, firstArg()) }
    },
    transactions = mockk<TransactionTemplate>().also {
      every { it.execute<Any?>(any()) } answers { firstArg<TransactionCallback<Any?>>().doInTransaction(mockk()) }
    },
  )

  private val shrine = world.createEntity { id -> add(id, Position.fromVec3(SHRINE)) }

  init {
    every { coins.heldBy(any(), any()) } returns 1_000_000L
    every { coins.pay(any(), any(), any(), any(), any()) } returns true
    every { playerBestias.findAllByMasterId(any()) } returns emptyList()
  }

  @Test
  fun `a master above the persecution threshold may not atone`() {
    val master = fixture.master(NEAR, owing(60))

    assertEquals(OpError.ATONEMENT_HONOR_TOO_HIGH, atonements.offer(world, master, shrine))
  }

  @Test
  fun `a master too far from the shrine is told so`() {
    val master = fixture.master(SHRINE + Vec3L(50, 0, 0), owing(120))

    assertEquals(OpError.TALK_OUT_OF_RANGE, atonements.offer(world, master, shrine))
  }

  @Test
  fun `the offer names the price and the bestias strong enough`() {
    val master = fixture.master(NEAR, owing(120))
    val strong = bestiaOf(master, level = 60)
    bestiaOf(master, level = 10)
    every { playerBestias.findAllByMasterId(fixture.masterIdOf(master)) } returns listOf(
      row(world.get(strong, OwnedBestia::class)!!.playerBestiaId, level = 1, stored = false),
      row(STORED_ID, level = 55, stored = true),
      row(STORED_ID + 1, level = 12, stored = true),
    )

    assertNull(atonements.offer(world, master, shrine))

    val sent = slot<SMSG>()
    verify { out.sendToPlayer(any(), capture(sent)) }
    val offer = sent.captured as AtonementOfferSMSG
    assertEquals(100_000L, offer.coins)
    assertEquals(50, offer.bestiaLevel)
    assertEquals(listOf(60 to false, 55 to true), offer.bestias.map { it.level to it.stored })
  }

  @Test
  fun `atoning with a bestia out in the world pays, takes it and wipes the debt`() {
    val master = fixture.master(NEAR, owing(120))
    val bestia = bestiaOf(master, level = 60)

    assertNull(atonements.atone(world, master, shrine, world.get(bestia, OwnedBestia::class)!!.playerBestiaId))

    verify { coins.pay(world, master, fixture.masterIdOf(master), 100_000L, CoinSource.ATONEMENT) }
    verify { loss.lose(world, bestia) }
    val honor = world.get(master, Honor::class)!!
    assertEquals(0, honor.shownValue)
    assertEquals(1, honor.atonements)
  }

  @Test
  fun `a second atonement in the same world costs double`() {
    val master = fixture.master(NEAR, owing(120))
    world.add(master, fixture.service.componentFor(owing(120), atonements = 1))
    val weak = bestiaOf(master, level = 60)

    val refusal = atonements.atone(world, master, shrine, world.get(weak, OwnedBestia::class)!!.playerBestiaId)

    assertEquals(OpError.ATONEMENT_BESTIA_UNFIT, refusal)
    every { coins.heldBy(any(), any()) } returns 150_000L
    val strong = bestiaOf(master, level = 80)
    assertEquals(OpError.ATONEMENT_CANNOT_AFFORD, atonements.atone(world, master, shrine, world.get(strong, OwnedBestia::class)!!.playerBestiaId))
  }

  @Test
  fun `the bestia the player drives is never given up`() {
    val master = fixture.master(NEAR, owing(120))
    val driven = bestiaOf(master, level = 70)

    val refusal = atonements.atone(world, driven, shrine, world.get(driven, OwnedBestia::class)!!.playerBestiaId)

    assertEquals(OpError.ATONEMENT_BESTIA_UNFIT, refusal)
    verify(exactly = 0) { loss.lose(any(), any()) }
  }

  @Test
  fun `atoning with a stored bestia checks its row and then gives it up`() {
    val master = fixture.master(NEAR, owing(120))
    val stored = row(STORED_ID, level = 55, stored = true, masterId = fixture.masterIdOf(master))
    every { playerBestias.findById(STORED_ID) } returns Optional.of(stored)

    assertNull(atonements.atone(world, master, shrine, STORED_ID))

    verify { loss.loseStored(STORED_ID) }
    assertEquals(0, world.get(master, Honor::class)!!.shownValue)
  }

  @Test
  fun `a stored bestia too weak for the price is refused`() {
    val master = fixture.master(NEAR, owing(120))
    val stored = row(STORED_ID, level = 20, stored = true, masterId = fixture.masterIdOf(master))
    every { playerBestias.findById(STORED_ID) } returns Optional.of(stored)

    assertNull(atonements.atone(world, master, shrine, STORED_ID))

    verify { out.sendToPlayer(any(), OperationErrorSMSG(OpError.ATONEMENT_BESTIA_UNFIT)) }
    verify(exactly = 0) { loss.loseStored(any()) }
    assertEquals(-100, world.get(master, Honor::class)!!.shownValue)
  }

  /** A ledger whose global honor is `20 - owed`, the start being 20. */
  private fun owing(owed: Int): HonorLedger {
    return HonorLedger(debt = owed, lastLossAt = fixture.now)
  }

  private var nextPlayerBestiaId = 1L

  private fun bestiaOf(master: EntityId, level: Int): EntityId {
    val account = world.get(master, Account::class)!!.accountId
    val at = world.get(master, Position::class)!!.toVec3L()

    return world.createEntity { id ->
      add(id, Account(accountId = account))
      add(id, OwnedBestia(fixture.masterIdOf(master), playerBestiaId = nextPlayerBestiaId++))
      add(id, Position.fromVec3(at))
      add(id, Level(level))
    }
  }

  private fun row(id: Long, level: Int, stored: Boolean, masterId: Long = 0): PlayerBestia {
    return mockk<PlayerBestia>().also {
      every { it.id } returns id
      every { it.level } returns level
      every { it.isStored } returns stored
      every { it.bestia.id } returns MOB_ID
      every { it.name } returns null
      every { it.master.id } returns masterId
    }
  }

  private companion object {
    val SHRINE = Vec3L(5_000, 5_000, 0)
    val NEAR = SHRINE + Vec3L(3, 0, 0)

    const val STORED_ID = 9_000L
    const val MOB_ID = 12L
  }
}
