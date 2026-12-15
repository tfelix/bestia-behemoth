package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.ecs.status.BaseStatusValues
import net.bestia.zone.battle.gear.ToolTerm
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.itemTemplatesOf
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.AltarEnchantment
import net.bestia.zone.item.enchant.AltarTier
import net.bestia.zone.item.enchant.EndowedWeapon
import net.bestia.zone.item.enchant.ItemEnchantmentId
import net.bestia.zone.item.enchant.itemEnchantmentScriptsOf
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.EquipmentSlots
import net.bestia.zone.item.equip.EquipmentStatusContributor
import net.bestia.zone.item.equip.script.EquipmentScriptRegistry
import net.bestia.zone.item.essence.essenceStatsOf
import net.bestia.zone.item.stat.ItemStatCatalog
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What an Altar enchantment gives its wearer, read the way every worn item is: through the status rebuild. */
class AltarEnchantmentEffectsTest {

  private val sut = EquipmentStatusContributor(
    EquipmentScriptRegistry(emptyList()),
    ItemStatCatalog(),
    itemTemplatesOf(),
    essenceStatsOf(),
    itemEnchantmentScriptsOf(
      ElementalBrand(), PackmulesMantle(), PrimordialAegis(), Bountiful(), Manathirst(), EndowedWeapon(),
    ),
  )
  private val world = testWorld()
  private val context = StatusValueRecalcContext(BaseStatusValues(1, 1, 1, 1, 1, 1), baseSpeed = 1f)

  @Test
  fun `a brand in the weapon hand strikes with its element and 2 percent more damage a point`() {
    val fighter = wearing(EquipmentSlot.RIGHT_HAND, bound(AltarEnchantment.FIRE_BRAND, AltarTier.RED))

    sut.contribute(context, world, fighter)

    assertEquals(Element.FIRE, context.weaponElement)
    assertEquals(16, context.attackPercent)
  }

  @Test
  fun `a passing endow overrides a brand's element while it lasts`() {
    val endow = ActiveItemEnchantment(
      ItemEnchantmentId.ENDOWED_WEAPON, strength = 60, value = Element.WATER.ordinal,
      endsAt = Instant.now().plusSeconds(60), level = 1,
    )
    val fighter = wearing(EquipmentSlot.RIGHT_HAND, bound(AltarEnchantment.FIRE_BRAND, AltarTier.BLUE), endow)

    sut.contribute(context, world, fighter)

    assertEquals(Element.WATER, context.weaponElement)
  }

  @Test
  fun `an enchantment works from the slot it fits, not only the weapon hand`() {
    val wearer = wearing(EquipmentSlot.GARMENT, bound(AltarEnchantment.PACKMULES_MANTLE, AltarTier.BLACKSTAR))

    sut.contribute(context, world, wearer)

    assertEquals(22, context.carryCapacityPercent)
  }

  @Test
  fun `a weapon enchantment in the off hand does nothing`() {
    val fighter = wearing(EquipmentSlot.LEFT_HAND, bound(AltarEnchantment.MANATHIRST, AltarTier.RED))

    sut.contribute(context, world, fighter)

    assertEquals(0, context.manaLeechPermille)
    assertNull(context.weaponElement)
  }

  @Test
  fun `a bountiful tool in hand doubles yield one percent a point`() {
    val gatherer = wearing(EquipmentSlot.RIGHT_HAND, bound(AltarEnchantment.BOUNTIFUL, AltarTier.ETERNITY))

    sut.contribute(context, world, gatherer)

    assertEquals(15, context.toolTerms[ToolTerm.DOUBLE_YIELD_CHANCE])
  }

  @Test
  fun `primordial aegis keeps the shorter last stand of it and unbreakable`() {
    context.lastStandCooldownSeconds = 120
    val wearer = wearing(EquipmentSlot.ARMOR, bound(AltarEnchantment.PRIMORDIAL_AEGIS, AltarTier.RIFTBORN))

    sut.contribute(context, world, wearer)

    assertEquals(120, context.lastStandCooldownSeconds)
  }

  private fun bound(enchantment: AltarEnchantment, tier: AltarTier): ActiveItemEnchantment {
    return enchantment.bound(tier)
  }

  private fun wearing(slot: EquipmentSlot, vararg enchantments: ActiveItemEnchantment): Long {
    val equipment = Equipment(availableSlotMask = EquipmentSlots.ALL)
    equipment.equip(slot, Equipment.EquippedItem(itemId = 1, uniqueId = 1L, enchantments = enchantments.toList()))

    return world.createEntity { id -> add(id, equipment) }
  }
}
