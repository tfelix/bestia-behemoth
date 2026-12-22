package net.bestia.zone.item.net

import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.session.ConnectionInfoService
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LootItemHandlerTest {

  private val world = testWorld()
  private val player = world.createEntity { }
  private val connections = ConnectionInfoService().also {
    it.activateSession(ACCOUNT, masterId = 2L, masterEntityId = player)
  }
  private val sut = LootItemHandler(connections, DeadActionGuard())

  @Test
  fun `the living reach for the item`() {
    sut.handle(world, LootItemCMSG(ACCOUNT, ITEM))

    assertTrue(world.has(player, ObtainItemIntent.LootItemIntent::class))
  }

  @Test
  fun `the dead pick nothing up`() {
    world.add(player, Dead())

    sut.handle(world, LootItemCMSG(ACCOUNT, ITEM))

    assertFalse(world.has(player, ObtainItemIntent.LootItemIntent::class))
  }

  private companion object {
    const val ACCOUNT = 1L
    const val ITEM = 99L
  }
}
