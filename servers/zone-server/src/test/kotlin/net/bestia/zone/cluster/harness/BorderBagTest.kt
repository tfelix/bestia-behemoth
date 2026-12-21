package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.LiveInventoryMirror
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import kotlin.test.Test

/** The east node changes the live bag of a master the west node simulates. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderBagTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  @Order(1)
  fun `a master far from the border gets what the east node grants`() {
    val master = player.masterEntityId()

    world.east.bean<LiveInventoryMirror>().grant(master, listOf(stack(amount = 3)))

    await().atMost(WAIT).until { heldInTheWest() == 3 }
  }

  @Test
  @Order(2)
  fun `a master the east node sees as a ghost gets it, and loses what the east node takes`() {
    player.standAtTheBorder()
    await().atMost(WAIT).until { player.isAtTheBorder() }
    val master = player.masterEntityId()
    await().atMost(WAIT).until { world.onTick(world.east) { isGhost(master) } }

    world.east.bean<LiveInventoryMirror>().grant(master, listOf(stack(amount = 2)))
    await().atMost(WAIT).until { heldInTheWest() == 5 }

    world.east.bean<LiveInventoryMirror>().take(master, stack(amount = 4))
    await().atMost(WAIT).until { heldInTheWest() == 1 }
  }

  private fun heldInTheWest(): Int {
    val master = player.masterEntityId()

    return world.onTick(world.west) {
      get(master, Inventory::class)!!.getItems().filter { it.itemId == ITEM_ID }.sumOf { it.amount }
    }
  }

  private fun stack(amount: Int): ReservedItem {
    return ReservedItem(
      offerSlotId = 0L, itemId = ITEM_ID, amount = amount, weight = 0, uniqueId = 0L, stackable = true,
      durability = 0, maxDurability = 0, slots = 0, upgradeLevel = 0, itemLevel = 1, rolledStats = emptyList(),
    )
  }

  private companion object {
    /** No item of the game: the live bag does not ask the catalogue. */
    const val ITEM_ID = 987_654L
  }
}
