package net.bestia.zone.entity.ecs

import net.bestia.protocol.AnimationComponentSMSGProto
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.util.EntityId

data class AnimationSMSG(
  override val entityId: Long,
  val currentAnimation: Animation.AnimationKind,
  val onEntityId: EntityId? = null,
) : EntitySMSG {
  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val animationComp = AnimationComponentSMSGProto.AnimationComponentSMSG.newBuilder()
      .setKind(currentAnimation.toProto())
      .setOnEntityId(onEntityId ?: 0L)

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setAnimation(animationComp))
  }

  companion object {
    fun Animation.AnimationKind.toProto(): AnimationComponentSMSGProto.AnimationKind =
      when (this) {
        Animation.AnimationKind.IDLE -> AnimationComponentSMSGProto.AnimationKind.IDLE
        Animation.AnimationKind.SLEEP -> AnimationComponentSMSGProto.AnimationKind.SLEEP
        Animation.AnimationKind.CHEER -> AnimationComponentSMSGProto.AnimationKind.CHEER
        Animation.AnimationKind.JUMP -> AnimationComponentSMSGProto.AnimationKind.JUMP
        Animation.AnimationKind.POINT -> AnimationComponentSMSGProto.AnimationKind.POINT
        Animation.AnimationKind.FLOURISH -> AnimationComponentSMSGProto.AnimationKind.FLOURISH
        Animation.AnimationKind.SIT -> AnimationComponentSMSGProto.AnimationKind.SIT
        Animation.AnimationKind.LIE -> AnimationComponentSMSGProto.AnimationKind.LIE
        Animation.AnimationKind.PICK_UP -> AnimationComponentSMSGProto.AnimationKind.PICK_UP
      }

    /** Null for a value this server does not know, which only a client built against a newer schema sends. */
    fun AnimationComponentSMSGProto.AnimationKind.fromProto(): Animation.AnimationKind? =
      when (this) {
        AnimationComponentSMSGProto.AnimationKind.IDLE -> Animation.AnimationKind.IDLE
        AnimationComponentSMSGProto.AnimationKind.SLEEP -> Animation.AnimationKind.SLEEP
        AnimationComponentSMSGProto.AnimationKind.CHEER -> Animation.AnimationKind.CHEER
        AnimationComponentSMSGProto.AnimationKind.JUMP -> Animation.AnimationKind.JUMP
        AnimationComponentSMSGProto.AnimationKind.POINT -> Animation.AnimationKind.POINT
        AnimationComponentSMSGProto.AnimationKind.FLOURISH -> Animation.AnimationKind.FLOURISH
        AnimationComponentSMSGProto.AnimationKind.SIT -> Animation.AnimationKind.SIT
        AnimationComponentSMSGProto.AnimationKind.LIE -> Animation.AnimationKind.LIE
        AnimationComponentSMSGProto.AnimationKind.PICK_UP -> Animation.AnimationKind.PICK_UP
        AnimationComponentSMSGProto.AnimationKind.UNRECOGNIZED -> null
      }
  }
}
