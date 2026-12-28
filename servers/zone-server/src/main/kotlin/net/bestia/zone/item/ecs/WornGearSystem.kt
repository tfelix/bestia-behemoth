package net.bestia.zone.item.ecs

import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.equip.LightSourceRules
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Component as SpringComponent

/**
 * Mirrors [Equipment] into [WornGear]. Equip, unequip and revalidation all change [Equipment] alone; this one place
 * makes each of them visible to others. [WornGear.show] skips a wearer with nothing new. The dirty flag of [Equipment]
 * cannot say so: a system later in the tick sets it, and the sync clears it before this one runs again.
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
      val gearGlow = if (dark) world.get(id, CombatStats::class)?.values?.glowMetres ?: 0 else 0
      get<WornGear>().show(equipment.getWorn(), dark, gearGlow)
    }
  }
}
