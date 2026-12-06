package net.bestia.zone.fishing

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.equip.EquipmentSlot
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

class SunkenStrongboxTest {

  private val stats = ItemStatCatalog().apply {
    load(
      mapOf(
        PLAIN_SWORD to sheet(baseLevel = 50),
        // Whisper of the Veil's numbers: base level 52, item level 94 once its fixed stats count.
        LEGENDARY_DAGGER to sheet(baseLevel = 52, ItemStat.AGI to 8, ItemStat.DEX to 6, ItemStat.CRIT to 4),
      )
    )
  }

  private val strongbox = SunkenStrongbox(
    catalogue = mockk {
      every { sunkenChestLevelsAbove } returns 20
      every { sunkenChestMaxLevel } returns 80
    },
    items = mockk { every { all() } returns listOf(gear(PLAIN_SWORD, 50), gear(LEGENDARY_DAGGER, 52)) },
    stats = stats,
    roller = ItemStatRoller(Random(1L)),
    bundles = mockk(relaxed = true),
    asyncJobExecutor = mockk(relaxed = true),
    worldView = mockk(relaxed = true),
    random = Random(1L),
  )

  @Test
  fun `a legendary whose base level fits the water stays out of the box`() {
    assertEquals(94, stats.sheetOf(LEGENDARY_DAGGER).itemLevel)

    repeat(50) {
      assertEquals(PLAIN_SWORD, strongbox.contentsFor(40..48)?.itemId)
    }
  }

  private fun sheet(baseLevel: Int, vararg fixed: Pair<ItemStat, Int>) = ItemStatSheet(
    baseLevel = baseLevel,
    stats = fixed.toMap(),
    randomStats = RandomStatTemplate(listOf(RandomStatTemplate.Slot(StatPool.OFFENSE.stats))),
  )

  private fun gear(id: Long, baseLevel: Int) = ItemTemplateRegistry.Template(
    id = id, baseLevel = baseLevel, weight = 100, stackable = false, maxDurability = 100,
    material = ItemMaterial.METAL, type = Item.ItemType.EQUIP, equipSlot = EquipmentSlot.RIGHT_HAND,
  )

  private companion object {
    const val PLAIN_SWORD = 1L
    const val LEGENDARY_DAGGER = 2L
  }
}
