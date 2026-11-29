package net.bestia.zone.faction.blessing

import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.status.StatusEffectScript
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.SignatureStrength
import net.bestia.zone.util.EntityId

/** A temple's Blessing: an hour of a small share of the Order's signature strength for a member who prayed there. */
abstract class Blessing(private val config: FactionConfig) : StatusEffectScript {

  protected abstract val faction: Faction

  override val isPersisted: Boolean = false

  override fun durationSeconds(level: Int): Double {
    return HOUR_SECONDS
  }

  override fun apply(
    world: World,
    entityId: EntityId,
    context: StatusValueRecalcContext,
    level: Int,
    sourceEntityId: EntityId?
  ) {
    SignatureStrength.grant(faction, context, config.temples.blessingPercent)
  }

  private companion object {
    const val HOUR_SECONDS = 3600.0
  }
}
