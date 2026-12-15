package net.bestia.zone.prop.piece.ecs

import net.bestia.zone.battle.ecs.effects.AreaEffectSystem
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.prop.piece.PieceDamage
import org.springframework.stereotype.Component as SpringComponent

/** Applies the tick's queued hits on building pieces that are not entities. */
@SpringComponent
class PieceDamageSystem(
  private val damage: PieceDamage,
) : System {
  override val phase = Phase.COMBAT
  override val after = setOf(AreaEffectSystem::class)

  override val reads: ComponentClassSet = damage.reads
  override val writes: ComponentClassSet = damage.writes

  override fun update(world: World, deltaTime: Float) {
    damage.apply(world)
  }
}
