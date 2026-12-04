package net.bestia.zone.item.ecs

import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.enchant.ItemEnchantmentId
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.LightSourceRules
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Component as SpringComponent

/**
 * Mirrors [Equipment] into [WornGear] every tick, the way [CarryCapacitySystem] mirrors the inventory. Equip,
 * unequip and revalidation all change [Equipment] alone; this one place makes each of them visible to others.
 *
 * Whether a worn light is lit follows [LightSourceRules], the rule [LightSourceSystem] burns it by; so does the glow
 * of gear like a lamp helm, while a Luminance enchantment glows by day too.
 */
@SpringComponent
class WornGearSystem(
  private val clock: BestiaClock
) : System {
  override val phase = Phase.ITEMS

  override val reads: ComponentClassSet = setOf(Equipment::class, CombatStats::class)
  override val writes: ComponentClassSet = setOf(WornGear::class)

  override fun update(world: World, deltaTime: Float) {
    val dark = LightSourceRules.isLit(clock.now())

    world.query(WornGear::class).each { id ->
      val equipment = world.get(id, Equipment::class) ?: return@each
      val lightLit = dark && equipment.get(EquipmentSlot.LIGHT_SOURCE) != null
      val gearGlow = if (dark) world.get(id, CombatStats::class)?.values?.glowMetres ?: 0 else 0
      val glow = maxOf(glowOf(equipment), gearGlow)
      get<WornGear>().show(equipment.getWorn().mapValues { (_, item) -> item.itemId }, lightLit, glow)
    }
  }

  /** A Luminance enchantment glows 1 m a point; two accessories with it glow as far as the brighter. */
  private fun glowOf(equipment: Equipment): Int {
    return equipment.getWorn().values
      .flatMap { it.enchantments }
      .filter { it.enchantment == ItemEnchantmentId.LUMINANCE }
      .maxOfOrNull { it.strength } ?: 0
  }
}
