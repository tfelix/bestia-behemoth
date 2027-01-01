package net.bestia.zone.item.ecs

import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.EquipmentSlots
import net.bestia.zone.item.stat.ItemStat
import net.bestia.zone.item.stat.StatValue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentId

class LiveInventoryMirrorTest {

  private lateinit var world: EcsWorld
  private lateinit var inventory: Inventory
  private lateinit var mirror: LiveInventoryMirror

  @BeforeEach
  fun setUp() {
    world = testWorld()
    mirror = LiveInventoryMirror(world)
    inventory = Inventory(mutableListOf())
  }

  @Test
  fun `a granted instance keeps its wear and its rolled stats`() {
    val holder = world.createEntity { id -> add(id, inventory) }
    val sword = reserved(uniqueId = 77L, stackable = false, durability = 12, stats = listOf(StatValue(ItemStat.STR, 3)))

    mirror.grant(holder, listOf(sword))

    val item = inventory.getItems().single()
    assertEquals(77L, item.uniqueId)
    assertEquals(12, item.durability)
    assertEquals(1, item.rolledStats.size)
  }

  @Test
  fun `a granted instance keeps its enchantments`() {
    val holder = world.createEntity { id -> add(id, inventory) }
    val seal = ActiveItemEnchantment(ItemEnchantmentId.POSTAL_SEAL, strength = 70)

    mirror.grant(holder, listOf(reserved(uniqueId = 77L, stackable = false).copy(enchantments = listOf(seal))))

    assertEquals(listOf(seal), inventory.getItems().single().enchantments)
  }

  @Test
  fun `taking a stack takes only that many`() {
    val holder = world.createEntity { id -> add(id, inventory) }
    inventory.addItem(Inventory.Item(itemId = 5L, amount = 10))

    assertTrue(mirror.take(holder, reserved(itemId = 5L, amount = 4)))
    assertEquals(6, inventory.getItems().single().amount)
  }

  @Test
  fun `taking a made stack leaves the plain pile alone`() {
    val holder = world.createEntity { id -> add(id, inventory) }
    val alice = ItemProvenance("Alice", "Genesis")
    inventory.addItem(Inventory.Item(itemId = 5L, amount = 3))
    inventory.addItem(Inventory.Item(itemId = 5L, amount = 3, provenance = alice))

    assertTrue(mirror.take(holder, reserved(itemId = 5L, amount = 3, provenance = alice)))
    assertEquals(listOf(null), inventory.getItems().map { it.provenance })
  }

  @Test
  fun `taking what the live inventory does not hold says so`() {
    val holder = world.createEntity { id -> add(id, inventory) }

    assertFalse(mirror.take(holder, reserved(uniqueId = 77L, stackable = false)))
  }

  /** The player put it on between the sale and this mirror of it. */
  @Test
  fun `a taken instance leaves the slot it is worn in, and nothing else does`() {
    val equipment = Equipment(availableSlotMask = EquipmentSlots.ALL)
    equipment.equip(EquipmentSlot.RIGHT_HAND, Equipment.EquippedItem(itemId = 11L, uniqueId = 77L))
    equipment.equip(EquipmentSlot.LEFT_HAND, Equipment.EquippedItem(itemId = 12L, uniqueId = 78L))
    val holder = world.createEntity { id ->
      add(id, inventory)
      add(id, equipment)
    }
    inventory.addItem(Inventory.Item(itemId = 11L, amount = 1, uniqueId = 77L, stackable = false, equipped = true))

    assertTrue(mirror.take(holder, reserved(itemId = 11L, uniqueId = 77L, stackable = false)))

    assertNull(equipment.get(EquipmentSlot.RIGHT_HAND))
    assertEquals(78L, equipment.get(EquipmentSlot.LEFT_HAND)?.uniqueId)
    assertTrue(inventory.isEmpty())
    assertTrue(world.has(holder, IsStatusValueDirty::class), "its stats go with it")
  }

  @Test
  fun `an offline holder is skipped, not failed`() {
    val offline = world.createEntity { }

    mirror.grant(offline, listOf(reserved()))
    assertFalse(mirror.take(offline, reserved()))
  }

  private fun reserved(
    itemId: Long = 1L,
    amount: Int = 1,
    uniqueId: Long = 0L,
    stackable: Boolean = true,
    durability: Int = 0,
    stats: List<StatValue> = emptyList(),
    provenance: ItemProvenance? = null,
  ): ReservedItem {
    return ReservedItem(
      offerSlotId = 1L, itemId = itemId, amount = amount, weight = 1, uniqueId = uniqueId, stackable = stackable,
      durability = durability, maxDurability = 20, slots = 0, upgradeLevel = 0, itemLevel = 1, rolledStats = stats,
      provenance = provenance,
    )
  }
}
