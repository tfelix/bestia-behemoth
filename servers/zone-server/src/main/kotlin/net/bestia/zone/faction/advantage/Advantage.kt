package net.bestia.zone.faction.advantage

import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.status.StackBehavior
import net.bestia.zone.battle.status.StatusEffectScript
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.SignatureStrength
import net.bestia.zone.util.EntityId

/**
 * An Order's Advantage: what it earned in the last world, as a buff on its signature strength and EXP for the whole
 * world. Its level is the Order's Advantage Points. [AdvantageSystem] keeps it on, so it is never stored.
 */
abstract class Advantage(private val config: FactionConfig) : StatusEffectScript {

  protected abstract val faction: Faction

  override val stackBehavior: StackBehavior = StackBehavior.REPLACE_IF_STRONGER

  override val isPersisted: Boolean = false

  override val isCancellable: Boolean = false

  override val showsCountdown: Boolean = false

  override fun durationSeconds(level: Int): Double {
    return Double.POSITIVE_INFINITY
  }

  override fun apply(
    world: World,
    entityId: EntityId,
    context: StatusValueRecalcContext,
    level: Int,
    sourceEntityId: EntityId?
  ) {
    SignatureStrength.grant(faction, context, config.advantage.percentFor(level))
    context.addExpGain(config.advantage.expPercentFor(level))
  }
}
