package net.bestia.zone.pantheon.blessing

import net.bestia.zone.battle.status.StatusEffectScript
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * A town priest's blessing in the name of the town's god. Level 1 is the everyday blessing, level 2 the stronger
 * one given on the god's feast. A rite, not a spell: kept out of the save and out of reach of a dispel.
 */
abstract class PatronBlessing : StatusEffectScript {

  override val isPersisted: Boolean = false

  override fun durationSeconds(level: Int): Double {
    return if (level >= FEAST_LEVEL) FEAST_SECONDS else EVERYDAY_SECONDS
  }

  override fun apply(
    world: World,
    entityId: EntityId,
    context: StatusValueRecalcContext,
    level: Int,
    sourceEntityId: EntityId?
  ) {
    grant(context, level.coerceIn(1, FEAST_LEVEL))
  }

  /** Adds this blessing's share to [context], [scale] 1 on an ordinary day and 2 on the feast. */
  protected abstract fun grant(context: StatusValueRecalcContext, scale: Int)

  companion object {
    const val EVERYDAY_LEVEL = 1
    const val FEAST_LEVEL = 2

    /**
     * A god's favour is the feast's blessing for a whole day. Its higher potency keeps a priest's everyday blessing
     * from replacing or shortening it.
     */
    const val FAVOUR_LEVEL = FEAST_LEVEL
    const val FAVOUR_POTENCY = 1

    private const val EVERYDAY_SECONDS = 3_600.0
    private const val FEAST_SECONDS = 3 * 3_600.0
  }
}
