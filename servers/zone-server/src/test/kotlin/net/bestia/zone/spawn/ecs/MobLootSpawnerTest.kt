package net.bestia.zone.spawn.ecs

import net.bestia.zone.config.WorldRulesConfig
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.FixedRandom
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.item.ecs.GroundItemDecay
import net.bestia.zone.item.ecs.GroundItemStack
import net.bestia.zone.item.ecs.LootClaim
import net.bestia.zone.item.ecs.LootProtection
import net.bestia.zone.geometry.Vec3L
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.bestia.zone.bestia.loot.LootDrop
import net.bestia.zone.bestia.persistence.LootItemRepository
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.item.stat.ItemStat
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.stat.ItemStatRoller
import net.bestia.zone.item.stat.ItemStatSheet
import net.bestia.zone.item.stat.RandomStatTemplate

class MobLootSpawnerTest {

  private val repository = mockk<LootItemRepository>().also {
    every { it.findAllDrops() } returns listOf(
      LootDrop(bestiaId = 1L, itemId = 50L, dropChance = 10_000),
      LootDrop(bestiaId = 3L, itemId = 51L, dropChance = 5_000),
      LootDrop(bestiaId = 4L, itemId = RING, dropChance = 10_000),
    )
  }

  private val itemStats = ItemStatCatalog().apply {
    load(
      mapOf(
        RING to ItemStatSheet(
          baseLevel = 10,
          randomStats = RandomStatTemplate(listOf(RandomStatTemplate.Slot(listOf(ItemStat.STR))))
        )
      )
    )
  }

  private val lootItems = LootItemEntitySpawner(WorldRulesConfig(tickRate = 20), mockk(relaxed = true), itemStats)

  // Near 1: every slot rolls, at top quality, so the cap alone decides the value.
  private val sut = MobLootSpawner(
    repository,
    lootItems,
    itemStats,
    ItemStatRoller(FixedRandom(0.999f)),
  )

  @Test
  fun `the drop table is read once, not once per kill`() {
    val world = testWorld()

    repeat(3) { sut.spawnLoot(world, bestiaId = 1L, pos = Vec3L(0, 0, 0), loot = null) }

    verify(exactly = 1) { repository.findAllDrops() }
  }

  @Test
  fun `a certain drop lands on the ground, a species without a table drops nothing`() {
    val world = testWorld()

    val dropped = sut.spawnLoot(world, bestiaId = 1L, pos = Vec3L(0, 0, 0), loot = null)
    val none = sut.spawnLoot(world, bestiaId = 2L, pos = Vec3L(0, 0, 0), loot = null)

    assertEquals(50L, world.get(dropped.single(), GroundItemStack::class)?.itemId)
    assertEquals(emptyList(), none)
  }

  /** Every stack is an entity that is simulated and saved, and a busy field drops thousands an hour. */
  @Test
  fun `kill loot leaves the ground sooner than what a player drops`() {
    val world = testWorld()

    val loot = sut.spawnLoot(world, bestiaId = 1L, pos = Vec3L(0, 0, 0), loot = null).single()
    val dropped = lootItems.spawnLootItem(world, itemId = 50L, amount = 1, pos = Vec3L(0, 0, 0))

    val lootGoneAt = world.get(loot, GroundItemDecay::class)!!.despawnAt
    val droppedGoneAt = world.get(dropped, GroundItemDecay::class)!!.despawnAt
    assertTrue(Duration.between(lootGoneAt, droppedGoneAt) > Duration.ofDays(4))
  }

  @Test
  fun `kill loot is protected for the side that won it`() {
    val world = testWorld()
    val loot = KillLootClaims.KillLoot(leadAccount = 9L) { listOf(LootClaim(setOf(9L, 10L), 6f)) }

    val dropped = sut.spawnLoot(world, bestiaId = 1L, pos = Vec3L(0, 0, 0), loot).single()

    val protection = world.get(dropped, LootProtection::class)
    assertEquals(setOf(9L, 10L), protection?.holders)
    assertEquals(6f, protection?.remainingSeconds)
  }

  @Test
  fun `a chance factor raises every drop's chance`() {
    val world = testWorld()

    val dropped = (1..50).flatMap {
      sut.spawnLoot(world, bestiaId = 3L, pos = Vec3L(0, 0, 0), loot = null, chanceFactor = 2.0)
    }

    assertEquals(50, dropped.size, "a 50% drop doubled always drops")
  }

  @Test
  fun `a plain drop carries no roll`() {
    val world = testWorld()

    val dropped = sut.spawnLoot(world, bestiaId = 1L, pos = Vec3L(0, 0, 0), loot = null, mobLevel = 60).single()

    assertNull(world.get(dropped, GroundItemStack::class)?.roll)
  }

  @Test
  fun `gear with random stats rolls them on the ground, better from a stronger mob`() {
    val world = testWorld()

    val weak = sut.spawnLoot(world, bestiaId = 4L, pos = Vec3L(0, 0, 0), loot = null, mobLevel = 15).single()
    val strong = sut.spawnLoot(world, bestiaId = 4L, pos = Vec3L(0, 0, 0), loot = null, mobLevel = 60).single()

    val weakStr = world.get(weak, GroundItemStack::class)?.roll?.stats?.single { it.stat == ItemStat.STR }?.value ?: 0
    val strongRoll = world.get(strong, GroundItemStack::class)?.roll!!
    val strongStr = strongRoll.stats.single { it.stat == ItemStat.STR }.value

    assertTrue(weakStr >= 1, "a level 15 mob still rolls the stat")
    assertTrue(strongStr > weakStr, "level 60 rolled STR $strongStr, level 15 rolled $weakStr")
    assertTrue(strongRoll.itemLevel > 10, "the rolled stat raises the item level above its base")
    assertEquals(strongRoll.itemLevel, world.get(strong, EntityVisual::class)?.itemLevel, "the client sees the rolled level")
  }

  private companion object {
    const val RING = 60L
  }
}
