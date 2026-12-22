package net.bestia.zone.battle.damage

import net.bestia.protocol.DamageEntitySMSGProto
import net.bestia.protocol.EnvelopeProto
import net.bestia.zone.message.CosmeticSMSG
import net.bestia.zone.util.EntityId

data class DamageEntitySMSG(
  val entityId: EntityId,
  override val sourceEntityId: EntityId,
  val attackId: Int,
  val damage: Int,
  val div: Int,
  val skillLevel: Int,
  val type: DamageType,
  val projectileItemId: Long = 0
) : CosmeticSMSG {

  enum class DamageType {
    MISS,
    NORMAL,
    CRIT,
    DODGE,
    HEAL,
    BLOCK;

    companion object {
      /** Exhaustive over [Damage], so a new result type is a compile error here rather than a silent NORMAL. */
      fun of(damage: Damage): DamageType = when (damage) {
        is Miss -> MISS
        is Blocked -> BLOCK
        is CriticalHit -> CRIT
        is Heal -> HEAL
        is HitDamage, is TrueDamage -> NORMAL
      }
    }
  }

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    // The client splits the damage evenly over the hits. More hits than damage would show zeros.
    val shownHits = div.coerceAtMost(damage.coerceAtLeast(1))
    val damageEntitySMSG = DamageEntitySMSGProto.DamageEntitySMSG.newBuilder()
      .setEntityId(entityId)
      .setSourceEntityId(sourceEntityId)
      .setAttackId(attackId)
      .setDamage(damage)
      .setDiv(shownHits)
      .setSkillLevel(skillLevel)
      .setType(mapDamageTypeToProto(type))
      .setProjectileItemId(projectileItemId.toInt())
      .build()

    return EnvelopeProto.Envelope.newBuilder()
      .setDamageEntity(damageEntitySMSG)
      .build()
  }

  private fun mapDamageTypeToProto(damageType: DamageType): DamageEntitySMSGProto.DamageType {
    return when (damageType) {
      DamageType.MISS -> DamageEntitySMSGProto.DamageType.MISS
      DamageType.NORMAL -> DamageEntitySMSGProto.DamageType.NORMAL
      DamageType.CRIT -> DamageEntitySMSGProto.DamageType.CRIT
      DamageType.DODGE -> DamageEntitySMSGProto.DamageType.DODGE
      DamageType.HEAL -> DamageEntitySMSGProto.DamageType.HEAL
      DamageType.BLOCK -> DamageEntitySMSGProto.DamageType.BLOCK
    }
  }

  companion object {
    fun fromItemHeal(receiverEntityId: Long, amount: Int): DamageEntitySMSG {
      return DamageEntitySMSG(
        entityId = receiverEntityId,
        sourceEntityId = receiverEntityId,
        attackId = 0,
        damage = amount,
        div = 0,
        skillLevel = 0,
        type = DamageType.HEAL
      )
    }
  }
}