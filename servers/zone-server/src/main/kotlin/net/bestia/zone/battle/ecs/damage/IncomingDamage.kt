package net.bestia.zone.battle.ecs.damage

import net.bestia.zone.ecs.codec.NotMirrored
import net.bestia.zone.battle.damage.HitKind
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.util.EntityId

@NotMirrored("Each node stages its own hits on a ghost and sends them to the owner")
class IncomingDamage() : Component {

  val amounts: MutableList<DamageAmount> = mutableListOf()

  /** One staged hit. [kind] lets a status that reacts to it tell a sword from a spell, see [HitKind]. */
  data class DamageAmount(
    val amount: Int,
    val sourceEntityId: EntityId,
    val kind: HitKind = HitKind.UNTYPED,
    val critical: Boolean = false,
  )

  fun add(amount: Int, sourceEntity: EntityId, kind: HitKind = HitKind.UNTYPED, critical: Boolean = false) {
    amounts.add(DamageAmount(amount, sourceEntity, kind, critical))
  }

  fun total(): Int {
    return amounts.sumOf { it.amount }
  }

  /** Hands over everything staged so far and keeps this instance for whatever is staged next. */
  fun drain(): List<DamageAmount> {
    val drained = amounts.toList()
    amounts.clear()
    return drained
  }
}
