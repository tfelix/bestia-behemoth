package net.bestia.zone.battle.ecs.skill

import net.bestia.protocol.CastingComponentSmsgProto
import net.bestia.protocol.CastingComponentSmsgProto.CastOutcome
import net.bestia.protocol.CastingComponentSmsgProto.CastWork
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.protocol.Vec3OuterClass
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.skill.SkillArea

/**
 * In-range broadcast of a running cast, driving the cast bar above the entity's head and the circle on the ground it
 * is about to hit. Produced by [Casting.toEntityMessage]; re-sent while the cast runs so the client stays corrected.
 */
data class CastingComponentSMSG(
  override val entityId: Long,
  val remainingSeconds: Float,
  val totalSeconds: Float,
  val removed: Boolean = false,
  /** 0 for a bar that is no cast, like a craft's. */
  val skillId: Long = 0,
  val outcome: CastOutcome = CastOutcome.CAST_INTERRUPTED,
  /** Null for a cast that hits no area. */
  val area: SkillArea? = null,
  /** Where [area] is aimed, null when it is centred on the caster. For [work], the voxel or the station worked at. */
  val targetPosition: Vec3L? = null,
  val work: CastWork = CastWork.CAST_WORK_NONE,
  val foundTreasure: Boolean = false,
) : EntitySMSG {

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val proto = CastingComponentSmsgProto.CastingComponentSMSG.newBuilder()
      .setRemainingSeconds(remainingSeconds)
      .setTotalSeconds(totalSeconds)
      .setRemoved(removed)
      .setSkillId(skillId.toInt())
      .setOutcome(outcome)
      .setWork(work)
      .setFoundTreasure(foundTreasure)
    area?.let { proto.setArea(it.toProto()) }
    targetPosition?.let { proto.setTargetPosition(Vec3OuterClass.Vec3.newBuilder().setX(it.x).setY(it.y).setZ(it.z)) }

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setCasting(proto))
  }
}
