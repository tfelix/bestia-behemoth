package net.bestia.zone.item.ecs

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.ecs.codec.ComponentCodec
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentId
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.EquipmentSlots
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WornGearSystemTest {

  private var now = NOON
  private val clock = mockk<BestiaClock> { every { now() } answers { now } }
  private val world: EcsWorld = testWorld(systems = listOf(WornGearSystem(clock)))

  @Test
  fun `worn gear follows equip and unequip`() {
    val entity = createWearer()
    val equipment = world.get(entity, Equipment::class)!!

    equipment.equip(EquipmentSlot.HEAD_UPPER, Equipment.EquippedItem(itemId = IRON_HELMET, uniqueId = 7))
    world.tick(0.1f)
    assertEquals(mapOf(EquipmentSlot.HEAD_UPPER to IRON_HELMET), wornGear(entity).itemIds)

    equipment.unequip(EquipmentSlot.HEAD_UPPER)
    world.tick(0.1f)
    assertEquals(emptyMap<EquipmentSlot, Long>(), wornGear(entity).itemIds)
  }

  /** It runs every tick for every master, so an unchanged outfit must not be resent to everyone in range. */
  @Test
  fun `unchanged gear is not resent`() {
    val entity = createWearer()
    world.get(entity, Equipment::class)!!
      .equip(EquipmentSlot.HEAD_UPPER, Equipment.EquippedItem(itemId = IRON_HELMET, uniqueId = 7))
    world.tick(0.1f)
    assertTrue(wornGear(entity).isDirty())
    wornGear(entity).clearDirty()

    world.tick(0.1f)

    assertFalse(wornGear(entity).isDirty())
  }

  @Test
  fun `unchanged gear is not worked out again`() {
    val enchantments = CountingList<ActiveItemEnchantment>()
    val entity = createWearer()
    world.get(entity, Equipment::class)!!
      .equip(EquipmentSlot.HEAD_UPPER, Equipment.EquippedItem(IRON_HELMET, uniqueId = 7, enchantments = enchantments))
    world.tick(0.1f)
    val readsOfFirstTick = enchantments.reads

    repeat(3) { world.tick(0.1f) }

    assertTrue(readsOfFirstTick > 0)
    assertEquals(readsOfFirstTick, enchantments.reads)
  }

  @Test
  fun `a new enchantment on a worn item shows`() {
    val helmet = Equipment.EquippedItem(itemId = IRON_HELMET, uniqueId = 7)
    val entity = createWearer()
    val equipment = world.get(entity, Equipment::class)!!
    equipment.equip(EquipmentSlot.HEAD_UPPER, helmet)
    world.tick(0.1f)

    val luminance = ActiveItemEnchantment(ItemEnchantmentId.LUMINANCE, strength = 4)
    equipment.replace(EquipmentSlot.HEAD_UPPER, helmet.copy(enchantments = listOf(luminance)))
    world.tick(0.1f)

    assertEquals(4, wornGear(entity).glowMetres)
  }

  /** The sync clears the dirty flags at the end of a tick, also of what the last systems of that tick changed. */
  @Test
  fun `a change shows although its dirty flag is cleared`() {
    val entity = createWearer()
    val equipment = world.get(entity, Equipment::class)!!
    world.tick(0.1f)

    equipment.equip(EquipmentSlot.HEAD_UPPER, Equipment.EquippedItem(itemId = IRON_HELMET, uniqueId = 7))
    equipment.clearDirty()
    world.tick(0.1f)

    assertEquals(mapOf(EquipmentSlot.HEAD_UPPER to IRON_HELMET), wornGear(entity).itemIds)
  }

  @Test
  fun `a wearer that came from another node still follows its equipment`() {
    val original = createWearer()
    world.get(original, Equipment::class)!!
      .equip(EquipmentSlot.HEAD_UPPER, Equipment.EquippedItem(itemId = IRON_HELMET, uniqueId = 7))
    world.tick(0.1f)
    val bytes = listOf(Equipment::class, WornGear::class).map { ComponentCodec.encode(world.get(original, it)!!) }

    val arrived = world.createEntity { id -> bytes.forEach { add(id, ComponentCodec.decode(it)) } }
    assertEquals(mapOf(EquipmentSlot.HEAD_UPPER to IRON_HELMET), wornGear(arrived).itemIds)

    world.get(arrived, Equipment::class)!!.unequip(EquipmentSlot.HEAD_UPPER)
    world.tick(0.1f)

    assertEquals(emptyMap<EquipmentSlot, Long>(), wornGear(arrived).itemIds)
  }

  /** Every neighbour node gets this component, and what the gear is made of is no business of a passer-by. */
  @Test
  fun `the worn items themselves are not sent to other nodes`() {
    val helmet = Equipment.EquippedItem(itemId = IRON_HELMET, uniqueId = 7)
    val upgraded = helmet.copy(uniqueId = 8, upgradeLevel = 9)

    val images = listOf(helmet, upgraded).map { item ->
      val wornGear = WornGear()
      wornGear.show(mapOf(EquipmentSlot.HEAD_UPPER to item), dark = false, gearGlow = 0)
      ComponentCodec.encode(wornGear)
    }

    assertArrayEquals(images[0], images[1])
  }

  @Test
  fun `a worn light is shown lit in the dark only`() {
    val entity = createWearer()
    world.get(entity, Equipment::class)!!
      .equip(EquipmentSlot.LIGHT_SOURCE, Equipment.EquippedItem(itemId = TORCH, uniqueId = 8))
    world.tick(0.1f)
    assertFalse(wornGear(entity).lightLit)

    now = MIDNIGHT
    world.tick(0.1f)

    assertTrue(wornGear(entity).lightLit)
    assertTrue(wornGear(entity).isDirty())
  }

  @Test
  fun `no light is lit without a light worn`() {
    now = MIDNIGHT
    val entity = createWearer()

    world.tick(0.1f)

    assertFalse(wornGear(entity).lightLit)
  }

  @Test
  fun `a lamp helm glows in the dark only`() {
    val entity = world.createEntity { id ->
      add(id, Equipment(availableSlotMask = EquipmentSlots.ALL))
      add(id, WornGear())
      add(id, CombatStats(CombatValues.OBJECT_BASELINE.copy(glowMetres = 6)))
    }
    world.tick(0.1f)
    assertEquals(0, wornGear(entity).glowMetres)

    now = MIDNIGHT
    world.tick(0.1f)

    assertEquals(6, wornGear(entity).glowMetres)

    world.get(entity, CombatStats::class)!!.values = CombatValues.OBJECT_BASELINE.copy(glowMetres = 9)
    world.tick(0.1f)
    assertEquals(9, wornGear(entity).glowMetres)

    now = NOON
    world.tick(0.1f)
    assertEquals(0, wornGear(entity).glowMetres)
  }

  private fun createWearer(): EntityId {
    return world.createEntity { id ->
      add(id, Equipment(availableSlotMask = EquipmentSlots.ALL))
      add(id, WornGear())
    }
  }

  private fun wornGear(entity: EntityId): WornGear {
    return world.get(entity, WornGear::class)!!
  }

  /** An empty list that counts how often someone looks through it. */
  private class CountingList<T> : AbstractList<T>() {
    var reads = 0
      private set

    override val size: Int
      get() {
        reads++
        return 0
      }

    override fun get(index: Int): T {
      throw IndexOutOfBoundsException(index)
    }
  }

  companion object {
    private const val IRON_HELMET = 87L
    private const val TORCH = 51L
    private val NOON = BestiaDateTime(year = 1, month = 1, day = 1, hour = 12, minute = 0, second = 0)
    private val MIDNIGHT = BestiaDateTime(year = 1, month = 1, day = 1, hour = 0, minute = 0, second = 0)
  }
}
