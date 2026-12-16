package net.bestia.zone.battle

import net.bestia.zone.battle.status.RemovalReason
import net.bestia.zone.util.EntityId

/** A change to the status effects of an entity of another node, as [StatusEffectService] was asked for it. */
sealed interface StatusDue {

  data class Apply(
    val definitionId: Long,
    val level: Int,
    val sourceEntityId: EntityId?,
    val durationSeconds: Double?,
    val amount: Int,
    val potency: Int,
    val pricePaid: Boolean,
  ) : StatusDue

  /** @property from only the effect this entity put there; null for the effect whoever put it there */
  data class Remove(val definitionId: Long, val reason: RemovalReason, val from: EntityId?) : StatusDue
}
