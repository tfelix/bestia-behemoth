package net.bestia.zone.companion.query

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.blackboard.BestiaEntities
import net.bestia.zone.blackboard.BlackboardRequest
import net.bestia.zone.blackboard.BlackboardService
import net.bestia.zone.blackboard.BoardVisit
import net.bestia.zone.blackboard.ecs.Blackboard
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.quest.QuestWorker
import net.bestia.zone.util.AccountId
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals

/** A commission from the app keeps every rule of the board, as if posted at the board of the master's home town. */
class CommissionCommandsTest {

  private val master = mockk<Master> {
    every { id } returns MASTER
    every { name } returns "Kaelin"
    every { homePostOffice } returns HOME
    every { homeSettlementName } returns "Ashfen"
  }
  private val owned = mockk<OwnedMasters> { every { find(ACCOUNT, MASTER) } returns master }
  private val boards = mockk<BlackboardService>()
  private val offices = mockk<PostOffices> {
    every { homeOf(HOME, "Ashfen") } returns HOME
    every { officeOf(HOME) } returns PostOffices.Office(HOME, "Ashfen", level = 2)
    every { doorOf(HOME) } returns Vec3L(100, 200, 0)
  }
  private val masters = mockk<MasterEntityResolver> { every { playedMasterEntityOf(MASTER) } returns null }
  private val liveWorld = testWorld()
  private val board = liveWorld.createEntity { id ->
    add(id, Blackboard(structureId = null))
    add(id, Position.fromVec3(Vec3L(500, 0, 0)))
  }
  private val blobby = liveWorld.createEntity { id ->
    add(id, OwnedBestia(MASTER, BLOBBY))
    add(id, Position.fromVec3(Vec3L(510, 0, 0)))
  }
  private val world = mockk<WorldView>().also { view ->
    every { view.read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(liveWorld) }
  }
  private val bestias = mockk<BestiaEntities> {
    every { liveEntityOf(BLOBBY) } returns blobby
    every { liveEntityOf(FAR_AWAY) } returns null
    every { nameOf(BLOBBY) } returns "Blobby"
  }

  /** Runs IO work at once, as if the account's inbox had nothing else queued. */
  private val inbox = object : AccountTaskExecutor {
    override fun onTick(accountId: AccountId, task: World.() -> Unit): CompletableFuture<Unit> {
      error("app commissions run on the IO lane")
    }

    override fun onIo(accountId: AccountId, task: () -> Unit): CompletableFuture<Unit> =
      CompletableFuture.completedFuture(task())
  }

  private val commands = CommissionCommands(
    owned, boards, mockk(relaxed = true), offices, masters, mockk(relaxed = true), mockk(relaxed = true), world, inbox,
    mockk(relaxed = true), bestias, mockk { every { settlementAt(any()) } returns AWAY }, mockk(relaxed = true),
  )

  @Test
  fun `a bestia at a board signs there in its own name`() {
    val visit = slot<BoardVisit>()
    every { boards.act(capture(visit), any()) } returns null
    every { offices.officeOf(AWAY) } returns PostOffices.Office(AWAY, "Eastholm", level = 2)

    val reply = commands.sign("c", ACCOUNT, ZoneQuery.SignCommission(MASTER, questId = 4, playerBestiaId = BLOBBY))

    assertEquals(ZoneAnswer.CommissionDone(null), reply.answer)
    assertEquals(QuestWorker(BLOBBY, "Blobby"), visit.captured.worker)
    assertEquals(AWAY, visit.captured.settlement)
    assertEquals(blobby, visit.captured.actorEntityId)
  }

  @Test
  fun `a bestia that stands at no board cannot sign from the app`() {
    val reply = commands.sign("c", ACCOUNT, ZoneQuery.SignCommission(MASTER, questId = 4, playerBestiaId = FAR_AWAY))

    assertEquals(ZoneAnswer.CommissionDone("BESTIA_NOT_AT_A_BOARD"), reply.answer)
    verify(exactly = 0) { boards.act(any(), any()) }
  }

  @Test
  fun `a commission from the app is posted at the board of the master's home town`() {
    val visit = slot<BoardVisit>()
    every { boards.act(capture(visit), any()) } returns null

    val reply = commands.post("c", ACCOUNT, ZoneQuery.PostCommission(MASTER, "BODYGUARD", days = 3, reward = 400, destination = 9, jobMinutes = 360))

    assertEquals(ZoneAnswer.CommissionDone(null), reply.answer)
    assertEquals(HOME, visit.captured.settlement)
    assertEquals(Vec3L(100, 200, 0), visit.captured.boardAt)
    verify { boards.act(any(), BlackboardRequest.PostBodyguard(9, 400, 3, 360)) }
  }

  @Test
  fun `the board's refusal comes back by its game code`() {
    every { boards.act(any(), any()) } returns OpError.COMMISSION_CANNOT_AFFORD_COLLATERAL

    val reply = commands.sign("c", ACCOUNT, ZoneQuery.SignCommission(MASTER, questId = 4))

    assertEquals(ZoneAnswer.CommissionDone("COMMISSION_CANNOT_AFFORD_COLLATERAL"), reply.answer)
  }

  @Test
  fun `a Transport from the app is packed from the bag at the home-town board`() {
    every { boards.act(any(), any()) } returns null

    commands.post(
      "c", ACCOUNT,
      ZoneQuery.PostCommission(MASTER, "TRANSPORT", days = 3, amount = 20, reward = 500, itemId = 8, destination = 9, jobMinutes = 240),
    )

    verify { boards.act(any(), BlackboardRequest.PostTransport(8, 20, 9, 500, 3, 240)) }
  }

  @Test
  fun `a Transport from the app without its goods or town is refused`() {
    val reply = commands.post("c", ACCOUNT, ZoneQuery.PostCommission(MASTER, "TRANSPORT", days = 1))

    assertEquals(null, reply.answer)
    verify(exactly = 0) { boards.act(any(), any()) }
  }

  private companion object {
    const val ACCOUNT = 1L
    const val MASTER = 5L
    const val HOME = 12
    const val AWAY = 13
    const val BLOBBY = 77L
    const val FAR_AWAY = 78L
  }
}
