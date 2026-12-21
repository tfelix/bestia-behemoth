package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.persistence.findByIdentifierOrThrow
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.trade.TradeRequestSMSG
import net.bestia.zone.trade.TradeService
import net.bestia.zone.trade.TradeStateSMSG
import net.bestia.zone.util.EntityId
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import kotlin.test.Test
import kotlin.test.assertEquals

/** A buyer the west node simulates trades with a seller the east node simulates, eight steps apart. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderTradeTest {

  private lateinit var world: SplitWorld
  private lateinit var buyer: PlayerAtTheBorder
  private lateinit var seller: PlayerAtTheBorder
  private var buyerMaster: EntityId = 0L
  private var sellerMaster: EntityId = 0L
  private var apple = 0L
  private var tradeId = 0L
  private var buyerHadApples = 0
  private var sellerHadApples = 0

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    buyer = PlayerAtTheBorder(world, stepsFromBorder = 4)
    seller = PlayerAtTheBorder(world, stepsFromBorder = 4)
    buyerMaster = buyer.masterEntityId()
    sellerMaster = seller.masterEntityId()
    apple = world.west.bean<ItemRepository>().findByIdentifierOrThrow("apple").id

    // Granted in the west: the handoff waits until the database has it, so the east node can reserve it.
    world.onTick(world.west) { add(sellerMaster, ObtainItemIntent.CreateItemIntent(apple, 3)) }
    await().atMost(WAIT).until { applesOf(sellerMaster, world.west) >= 3 }

    buyer.standAtTheBorder()
    await().atMost(WAIT).until { buyer.isAtTheBorder() }
    seller.putAcrossTheBorder(sellerMaster)
    await().atMost(WAIT).until { world.east.bean<ConnectionInfoService>().hasActiveSession(seller.accountId) }
    await().atMost(WAIT).until { world.onTick(world.west) { isGhost(sellerMaster) } && applesOf(sellerMaster, world.west) >= 3 }

    buyerHadApples = applesOf(buyerMaster, world.west)
    sellerHadApples = applesOf(sellerMaster, world.east)
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  @Order(1)
  fun `a player asked from across the border gets the prompt`() {
    tradeId = ask()
  }

  @Test
  @Order(2)
  fun `the answer reaches the node that hosts the trade`() {
    world.east.bean<TradeService>().answerRequest(seller.accountId, tradeId, accept = true)

    await().atMost(WAIT).until { statesOf(buyer).any { it.status == TradeStateSMSG.Status.OPEN } }
  }

  @Test
  @Order(3)
  fun `what the seller offers leaves the live bag on its own node`() {
    val pile = world.onTick(world.east) {
      get(sellerMaster, Inventory::class)!!.getItems().first { it.itemId == apple && it.amount >= 2 }.playerItemId
    }

    world.east.bean<TradeService>().offerItem(seller.accountId, tradeId, pile, 2)

    await().atMost(WAIT).until { applesOf(sellerMaster, world.east) == sellerHadApples - 2 }
    await().atMost(WAIT).until { statesOf(buyer).last().partnerOffer.sumOf { it.amount } == 2 }
  }

  @Test
  @Order(4)
  fun `locked and confirmed by both, the apples lie in the buyer's bag`() {
    val west = world.west.bean<TradeService>()
    val east = world.east.bean<TradeService>()
    west.setLock(buyer.accountId, tradeId, locked = true)
    east.setLock(seller.accountId, tradeId, locked = true)
    await().atMost(WAIT).until { statesOf(buyer).last().let { it.ownLocked && it.partnerLocked } }

    west.confirm(buyer.accountId, tradeId)
    east.confirm(seller.accountId, tradeId)

    await().atMost(WAIT).until { applesOf(buyerMaster, world.west) == buyerHadApples + 2 }
    await().atMost(WAIT).until { statesOf(seller).last().status == TradeStateSMSG.Status.COMPLETED }
    assertEquals(sellerHadApples - 2, applesOf(sellerMaster, world.east))
  }

  @Test
  @Order(5)
  fun `the seller is free for the next trade, and can call it off from its own node`() {
    val second = ask()

    world.east.bean<TradeService>().cancel(seller.accountId, second)

    // Only a seller that both nodes let go again can be asked a third time.
    await().atMost(WAIT).until { ask(wait = false) != null }
  }

  @Test
  @Order(6)
  fun `an open trade ends when the seller walks off on its own node`() {
    val third = prompts().last().tradeId
    world.east.bean<TradeService>().answerRequest(seller.accountId, third, accept = true)
    await().atMost(WAIT).until { statesOf(buyer).last().let { it.tradeId == third && it.status == TradeStateSMSG.Status.OPEN } }

    world.onTick(world.east) { get(sellerMaster, Position::class)!!.x += 40 }

    await().atMost(WAIT).until { statesOf(buyer).last().let { it.tradeId == third && it.status == TradeStateSMSG.Status.CANCELLED } }
  }

  /** @return the trade the seller was asked into */
  private fun ask(): Long {
    await().atMost(WAIT).until { ask(wait = false) != null }

    return prompts().last().tradeId
  }

  private fun ask(wait: Boolean): Long? {
    check(!wait)
    val before = prompts().size
    world.west.bean<TradeService>().requestTrade(buyer.accountId, sellerMaster)
    Thread.sleep(300)

    return prompts().drop(before).lastOrNull()?.tradeId
  }

  private fun prompts(): List<TradeRequestSMSG> {
    return seller.toldByTheWestNode().filterIsInstance<TradeRequestSMSG>()
  }

  private fun statesOf(player: PlayerAtTheBorder): List<TradeStateSMSG> {
    return player.toldByTheWestNode().filterIsInstance<TradeStateSMSG>()
  }

  private fun applesOf(master: EntityId, node: ZoneNode): Int {
    return world.onTick(node) {
      get(master, Inventory::class)?.getItems().orEmpty().filter { it.itemId == apple }.sumOf { it.amount }
    }
  }
}
