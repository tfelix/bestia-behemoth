package net.bestia.zone.treasure

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.treasure.TreasureTier
import net.bestia.zone.battle.gear.ToolKind
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.item.stat.ItemStat
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.stat.ItemStatRoller
import net.bestia.zone.item.stat.ItemStatSheet
import net.bestia.zone.item.stat.RandomStatTemplate
import net.bestia.zone.item.stat.StatPool
import org.junit.jupiter.api.Test
import java.util.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TreasureLootTest {

  private val loot = TreasureLoot(
    reserve = mockk(relaxed = true),
    money = mockk(relaxed = true),
    commodities = mockk { every { coinItemId() } returns null },
    items = mockk { every { idOf(any()) } answers { ITEM_IDS[firstArg()] } },
    stats = mockk { every { withRandomStats() } returns emptyList() },
    roller = mockk(),
    random = Random(1L),
  )

  @Test
  fun `a cache on a young battlefield holds what the dead dropped`() {
    repeat(20) {
      val contents = loot.roll(TreasureTier.MODEST, excavationLevel = 0, battlefieldAge = 0.1)

      assertTrue(contents.any { it.itemId == SCRAP }, "no scrap in $contents")
    }
  }

  @Test
  fun `an old battlefield and any other site hold no battle junk`() {
    for (age in listOf(0.8, Double.NaN)) {
      repeat(20) {
        val contents = loot.roll(TreasureTier.MODEST, excavationLevel = 0, battlefieldAge = age)

        assertFalse(contents.any { it.itemId == SCRAP || it.itemId == BONE }, "junk at age $age: $contents")
      }
    }
  }

  @Test
  fun `the top item comes from the cache's level band, never a tool`() {
    val stats = ItemStatCatalog().apply {
      load(
        mapOf(
          KNIFE to gearSheet(baseLevel = 4),
          PICKAXE to gearSheet(baseLevel = 10),
          // Whisper of the Veil's numbers: base level 52, item level 94 once its fixed stats count.
          LEGENDARY_DAGGER to gearSheet(baseLevel = 52, ItemStat.AGI to 8, ItemStat.DEX to 6, ItemStat.CRIT to 4),
        )
      )
    }
    val loot = TreasureLoot(
      reserve = mockk(relaxed = true),
      money = mockk(relaxed = true),
      commodities = mockk { every { coinItemId() } returns null },
      items = mockk {
        every { idOf(any()) } answers { ITEM_IDS[firstArg()] }
        every { templateOf(any()) } answers { template(firstArg()) }
      },
      stats = stats,
      roller = ItemStatRoller(Random(1L)),
      random = Random(1L),
    )

    // Excavation 15 makes the top item certain.
    val gear = List(50) { loot.roll(TreasureTier.POOR, excavationLevel = 15, battlefieldAge = Double.NaN) }
      .flatten()
      .filter { it.itemId in setOf(KNIFE, PICKAXE, LEGENDARY_DAGGER) }

    assertEquals(50, gear.size)
    assertTrue(gear.all { it.itemId == KNIFE }, "${gear.map { it.itemId }.toSet()}")
  }

  private fun gearSheet(baseLevel: Int, vararg fixed: Pair<ItemStat, Int>) = ItemStatSheet(
    baseLevel = baseLevel,
    stats = fixed.toMap(),
    randomStats = RandomStatTemplate(listOf(RandomStatTemplate.Slot(StatPool.ATTRIBUTE.stats))),
  )

  private fun template(id: Long) = ItemTemplateRegistry.Template(
    id = id, baseLevel = 1, weight = 100, stackable = false, maxDurability = 100, material = ItemMaterial.METAL,
    type = Item.ItemType.EQUIP, equipSlot = EquipmentSlot.RIGHT_HAND,
    toolKind = if (id == PICKAXE) ToolKind.MINING else null,
  )

  private companion object {
    const val KNIFE = 1L
    const val PICKAXE = 2L
    const val LEGENDARY_DAGGER = 3L
    const val SCRAP = 612L
    const val BONE = 108L

    val ITEM_IDS = mapOf("rusted_scrap" to SCRAP, "bone_shard" to BONE, "rough_gem" to 60L, "sea_pearl" to 61L)
  }
}
