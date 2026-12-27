package net.bestia.zone.item.loot

import io.mockk.mockk
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.stat.ItemRoll
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.stat.ItemStatSheet
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** The client draws a drop's glow from the level it is told here. */
class DroppedItemLevelTest {

  private val itemStats = ItemStatCatalog().also { it.load(mapOf(SWORD to ItemStatSheet(baseLevel = 40))) }
  private val spawner = LootItemEntitySpawner(WorldRulesConfig(tickRate = 20), mockk(relaxed = true), itemStats)
  private val world = testWorld()

  @Test
  fun `a plain drop shows the level of its item`() {
    assertEquals(40, levelShown())
  }

  @Test
  fun `a rolled drop shows the level of its roll`() {
    assertEquals(55, levelShown(roll = ItemRoll(stats = emptyList(), sockets = 1, itemLevel = 55)))
  }

  @Test
  fun `a copy somebody dropped shows its own level`() {
    assertEquals(62, levelShown(itemLevel = 62))
  }

  private fun levelShown(roll: ItemRoll? = null, itemLevel: Int? = null): Int? {
    val dropped = spawner.spawnLootItem(
      world, itemId = SWORD, amount = 1, pos = Vec3L(0, 0, 0), roll = roll, itemLevel = itemLevel,
    )

    return world.get(dropped, EntityVisual::class)?.itemLevel
  }

  private companion object {
    const val SWORD = 18L
  }
}
