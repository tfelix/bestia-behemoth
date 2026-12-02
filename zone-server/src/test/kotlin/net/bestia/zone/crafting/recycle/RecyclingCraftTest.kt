package net.bestia.zone.crafting.recycle

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.ecs.skill.Crafting
import net.bestia.zone.crafting.CraftingFixture
import net.bestia.zone.crafting.CraftingFixture.Companion.MASTER_ID
import net.bestia.zone.crafting.CraftingFixture.Companion.SKILL_ID
import net.bestia.zone.crafting.CraftingFixture.Companion.instance
import net.bestia.zone.crafting.CraftingFixture.Companion.recipe
import net.bestia.zone.crafting.Recipe
import net.bestia.zone.crafting.RecipeEffect
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.message.OperationErrorSMSG
import org.junit.jupiter.api.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecyclingCraftTest {

  private val forgeSword = recipe(
    id = 1, identifier = "IRON_SWORD", output = Recipe.ItemStack(SWORD, 1), station = StaticEntityKind.FORGE,
    inputs = listOf(Recipe.ItemStack(IRON, 2), Recipe.ItemStack(LEATHER, 1)), craftSeconds = 20f,
  )
  private val recycleAtForge = recycleAt(id = 2, StaticEntityKind.FORGE)
  private val recycleAtWorkbench = recycleAt(id = 3, StaticEntityKind.WORKBENCH)

  @Test
  fun `a recycling at the forge gives back part of the sword and destroys it`() {
    // Succeeds, and every fraction rounds down: 1.4 iron gives 1, 0.7 leather gives none.
    val fixture = fixture(roll = 0f, rounding = 0.99)
    val crafter = fixture.givenCrafter(items = listOf(instance(SWORD, uniqueId = 77)), knownSkills = mapOf(SKILL_ID to 1))

    assertNull(fixture.service.start(fixture.world, crafter, recycleAtForge.id, targetUniqueId = 77))
    fixture.finishCraftOf(crafter)

    val grants = fixture.world.get(crafter, ObtainItemIntent.CreateItemsIntent::class)!!.grants
    assertEquals(listOf(IRON to 1), grants.map { it.itemId to it.amount })
    assertTrue(fixture.inventoryOf(crafter).getItems().none { it.uniqueId == 77L })
    verify { fixture.inventoryService.destroyInstance(MASTER_ID, 77L, null) }
  }

  @Test
  fun `a recycling takes half the time the sword took to make`() {
    val fixture = fixture(roll = 0f, rounding = 0.99)
    val crafter = fixture.givenCrafter(items = listOf(instance(SWORD, uniqueId = 77)), knownSkills = mapOf(SKILL_ID to 1))

    fixture.service.start(fixture.world, crafter, recycleAtForge.id, targetUniqueId = 77)

    assertEquals(10f, fixture.world.get(crafter, Crafting::class)!!.totalSeconds)
  }

  @Test
  fun `a sword made at the forge is not recycled at a workbench`() {
    val fixture = fixture(roll = 0f, rounding = 0.99).withStation(StaticEntityKind.WORKBENCH)
    val crafter = fixture.givenCrafter(items = listOf(instance(SWORD, uniqueId = 77)), knownSkills = mapOf(SKILL_ID to 1))

    assertEquals(
      OpError.CRAFT_NOT_POSSIBLE,
      fixture.service.start(fixture.world, crafter, recycleAtWorkbench.id, targetUniqueId = 77),
    )
  }

  @Test
  fun `a failed recycling destroys the sword and gives nothing`() {
    val fixture = fixture(roll = 0.99f, rounding = 0.0)
    val crafter = fixture.givenCrafter(items = listOf(instance(SWORD, uniqueId = 77)), knownSkills = mapOf(SKILL_ID to 1))

    fixture.service.start(fixture.world, crafter, recycleAtForge.id, targetUniqueId = 77)
    fixture.finishCraftOf(crafter)

    assertNull(fixture.world.get(crafter, ObtainItemIntent.CreateItemsIntent::class))
    assertTrue(fixture.inventoryOf(crafter).getItems().none { it.uniqueId == 77L })
    verify { fixture.inventoryService.destroyInstance(MASTER_ID, 77L, null) }
    verify { fixture.outMessageProcessor.sendToPlayer(any<Long>(), OperationErrorSMSG(OpError.CRAFT_ITEM_DESTROYED)) }
  }

  @Test
  fun `Scavenger turns a roll that would fail into a success`() {
    // 0.75 misses the 70% of a level 1 item, and makes it under the 80% Scavenger Lv. 1 gives.
    val unskilled = fixture(roll = 0.75f, rounding = 0.99)
    val novice = unskilled.givenCrafter(items = listOf(instance(SWORD, uniqueId = 77)), knownSkills = mapOf(SKILL_ID to 1))
    unskilled.service.start(unskilled.world, novice, recycleAtForge.id, targetUniqueId = 77)
    unskilled.finishCraftOf(novice)

    val skilled = fixture(roll = 0.75f, rounding = 0.99)
    val scavenger = skilled.givenCrafter(
      items = listOf(instance(SWORD, uniqueId = 77)), knownSkills = mapOf(SKILL_ID to 1, SCAVENGER_SKILL to 1),
    )
    skilled.service.start(skilled.world, scavenger, recycleAtForge.id, targetUniqueId = 77)
    skilled.finishCraftOf(scavenger)

    assertNull(unskilled.world.get(novice, ObtainItemIntent.CreateItemsIntent::class))
    assertEquals(1, skilled.world.get(scavenger, ObtainItemIntent.CreateItemsIntent::class)?.grants?.size)
  }

  private fun fixture(roll: Float, rounding: Double): CraftingFixture {
    val random = mockk<Random> {
      every { nextFloat() } returns roll
      every { nextDouble() } returns rounding
    }
    val fixture = CraftingFixture(
      listOf(forgeSword, recycleAtForge, recycleAtWorkbench),
      skillIds = mapOf("M_SCAVENGER" to SCAVENGER_SKILL),
      random = random,
    ).withStation(StaticEntityKind.FORGE)
    every { fixture.itemTemplates.idOf("gold_bar") } returns GOLD_BAR
    fixture.stackableGear[SWORD] = ItemTemplateRegistry.Template(
      id = SWORD, baseLevel = 1, weight = 100, stackable = false, maxDurability = 100, material = ItemMaterial.METAL,
      type = Item.ItemType.EQUIP,
    )

    return fixture
  }

  private fun recycleAt(id: Long, station: StaticEntityKind) = recipe(
    id = id, identifier = "RECYCLE_AT_$station", effect = RecipeEffect.RECYCLE, inputs = emptyList(), station = station,
    baseSuccessChance = 0f,
  )

  private companion object {
    const val SWORD = 50L
    const val IRON = 60L
    const val LEATHER = 61L
    const val GOLD_BAR = 62L
    const val SCAVENGER_SKILL = 200L
  }
}
