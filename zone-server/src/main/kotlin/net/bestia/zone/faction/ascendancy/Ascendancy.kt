package net.bestia.zone.faction.ascendancy

import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.status.StatusEffectScript
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.SignatureStrength
import net.bestia.zone.util.EntityId

/**
 * An Order's Ascendancy: a small share of its signature strength for a member inside a province the Order dominates.
 * [AscendancySystem] puts it on and takes it off, so it has no clock and is never stored.
 */
abstract class Ascendancy(private val config: FactionConfig) : StatusEffectScript {

  protected abstract val faction: Faction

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
    SignatureStrength.grant(faction, context, config.influence.ascendancyPercent)
  }
}
