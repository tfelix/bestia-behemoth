package net.bestia.zone.cluster.harness

import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.SelectActiveEntityProto.SelectActiveEntity
import net.bestia.zone.battle.ecs.status.StatusPoints
import net.bestia.zone.cluster.ghost.ChangeForOwner
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.BagTakes
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.master.status.StatusAttribute
import net.bestia.zone.master.status.StatusPointInvestment
import net.bestia.zone.master.status.StatusPointSpending
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import net.bestia.zone.workexp.WorkExpLedger
import net.bestia.zone.workexp.WorkPaidUntil
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A player drives a bestia on the east node, and its master stands on the west node. What the east node does
 * to its copy of the master has to reach the master.
 */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderWritesToTheMasterTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var master: EntityId = 0L
  private var coin = 0L

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
    master = player.masterEntityId()
    coin = world.west.bean<CommodityItems>().coinItemId()!!
    val west = world.west.bean<ConnectionInfoService>()
    val bestia = west.getOwnedEntitiesByMaster(player.accountId, west.getMasterId(player.accountId)).first().entityId
    player.holdStill(bestia)
    player.putAcrossTheBorder(bestia)
    await().atMost(WAIT).until { world.onTick(world.east) { isAlive(bestia) && !isGhost(bestia) } }

    val select = SelectActiveEntity.newBuilder().setEntityId(bestia)
    world.west.bean<ClientInbound>().received(player.accountId, Envelope.newBuilder().setSelectActiveEntity(select).build())
    await().atMost(WAIT).until { world.onTick(world.east) { isGhost(master) && has(master, Inventory::class) } }
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  @Order(1)
  fun `items made for the copy go into the master's bag`() {
    val before = coinsOf(world.west)

    world.onTick(world.east) { add(master, CreateItemsIntent(listOf(CreateItemIntent(coin, 7)))) }

    await().atMost(WAIT).until { coinsOf(world.west) == before + 7 }
    assertEquals(false, world.onTick(world.east) { has(master, CreateItemsIntent::class) })
  }

  @Test
  @Order(2)
  fun `units taken from the copy's bag leave the master's bag`() {
    val before = coinsOf(world.west)
    await().atMost(WAIT).until { coinsOf(world.east) == before }

    world.onTick(world.east) { BagTakes.take(this, master, coin, 3) }

    await().atMost(WAIT).until { coinsOf(world.west) == before - 3 }
  }

  @Test
  @Order(3)
  fun `a small change to the copy is made to the master too`() {
    world.onTick(world.east) { ChangeForOwner.owe(this, master, WorkPaidUntil(PAID_UNTIL)) }

    await().atMost(WAIT).until { world.onTick(world.west) { get(master, WorkExpLedger::class)?.paidUntilMs } == PAID_UNTIL }
  }

  @Test
  @Order(4)
  fun `status points are spent on the master`() {
    world.onTick(world.west) { get(master, StatusPoints::class)!!.value = 50 }

    world.onTick(world.east) {
      val spending = world.east.bean<StatusPointSpending>()
      spending.spend(this, player.accountId, master, listOf(StatusPointInvestment(StatusAttribute.STRENGTH, 1)))
    }

    await().atMost(WAIT).until { world.onTick(world.west) { get(master, StatusPoints::class)!!.value } < 50 }
  }

  private fun coinsOf(node: ZoneNode): Int {
    return world.onTick(node) { coinsHeld(this) }
  }

  private fun coinsHeld(world: World): Int {
    return world.get(master, Inventory::class)?.getItems().orEmpty().filter { it.itemId == coin }.sumOf { it.amount }
  }

  private companion object {
    const val PAID_UNTIL = 123_456_789L
  }
}
