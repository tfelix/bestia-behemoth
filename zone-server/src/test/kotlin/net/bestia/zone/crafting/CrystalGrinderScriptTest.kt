package net.bestia.zone.crafting

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.casting.ReagentPayment
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.script.ScriptArgs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CrystalGrinderScriptTest {

  private val items = mockk<ItemTemplateRegistry> {
    every { idOf("mana_crystal") } returns MANA_CRYSTAL
    every { idOf("mana_dust") } returns MANA_DUST
  }

  private val grinder = CrystalGrinderScript(items, ReagentPayment(mockk(relaxed = true), mockk(relaxed = true)))

  @Test
  fun `grinding takes one crystal from the bag and grants three dust`() {
    val world = testWorld()
    val user = world.createEntity { id ->
      add(id, Master(masterId = 1L))
      add(id, Inventory(mutableListOf(Inventory.Item(MANA_CRYSTAL, 2))))
    }

    assertTrue(grinder.execute(world, user, ScriptArgs.EMPTY))

    val crystalsLeft = world.get(user, Inventory::class)!!.getItems().filter { it.itemId == MANA_CRYSTAL }.sumOf { it.amount }
    assertEquals(1, crystalsLeft)
    val grant = world.get(user, CreateItemsIntent::class)!!.grants.single()
    assertEquals(MANA_DUST, grant.itemId)
    assertEquals(CrystalGrinderScript.DUST_PER_CRYSTAL, grant.amount)
  }

  @Test
  fun `without a crystal the grinder is kept and nothing is granted`() {
    val world = testWorld()
    val user = world.createEntity { id ->
      add(id, Master(masterId = 1L))
      add(id, Inventory(mutableListOf<Inventory.Item>()))
    }

    assertFalse(grinder.execute(world, user, ScriptArgs.EMPTY))
    assertNull(world.get(user, CreateItemsIntent::class))
  }

  private companion object {
    const val MANA_CRYSTAL = 6L
    const val MANA_DUST = 13L
  }
}
