package net.bestia.zone.battle.damage

import net.bestia.protocol.EnvelopeProto
import net.bestia.protocol.SkillFxSMSGProto
import net.bestia.protocol.Vec3OuterClass
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.CosmeticSMSG
import net.bestia.zone.util.EntityId

/** Tells the client to draw a skill. What it does to anyone travels in other messages. */
data class SkillFxSMSG(
  override val sourceEntityId: EntityId,
  val skillId: Long,
  val skillLevel: Int,
  /** Who the skill lands on, or null for a place. */
  val targetEntityId: EntityId?,
  val at: Vec3L,
  val moment: Moment,
) : CosmeticSMSG {

  enum class Moment {
    /** The cast takes effect. Sent once per cast, ahead of its damage. */
    RESOLVED,

    /** One strike of a skill that keeps acting: a channel's beat, or a meteor of a storm. */
    STRUCK,
  }

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val skillFx = SkillFxSMSGProto.SkillFxSMSG.newBuilder()
      .setSourceEntityId(sourceEntityId)
      .setSkillId(skillId.toInt())
      .setSkillLevel(skillLevel)
      .setTargetEntityId(targetEntityId ?: 0L)
      .setAt(Vec3OuterClass.Vec3.newBuilder().setX(at.x).setY(at.y).setZ(at.z))
      .setMoment(toProto(moment))
      .build()

    return EnvelopeProto.Envelope.newBuilder()
      .setSkillFx(skillFx)
      .build()
  }

  private fun toProto(moment: Moment): SkillFxSMSGProto.SkillFxMoment {
    return when (moment) {
      Moment.RESOLVED -> SkillFxSMSGProto.SkillFxMoment.SKILL_RESOLVED
      Moment.STRUCK -> SkillFxSMSGProto.SkillFxMoment.SKILL_STRUCK
    }
  }
}
