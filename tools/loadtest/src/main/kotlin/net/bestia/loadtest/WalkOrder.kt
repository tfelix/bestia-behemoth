package net.bestia.loadtest

import net.bestia.protocol.DeltaPathProto.DeltaPath
import net.bestia.protocol.MoveEntityProto.MoveEntity
import net.bestia.protocol.Vec3OuterClass.Vec3

/** A click on the ground as the real client sends it: the goal, and the tiles it already walks towards it. */
object WalkOrder {

  fun of(entityId: Long, steps: List<Vec3>): MoveEntity {
    return MoveEntity.newBuilder()
      .setEntityId(entityId)
      .addWaypoints(steps.last())
      .setFirstLeg(deltaPathOf(steps))
      .build()
  }

  private fun deltaPathOf(steps: List<Vec3>): DeltaPath {
    val path = DeltaPath.newBuilder().setFirst(steps.first())
    for ((from, to) in steps.zipWithNext()) {
      path.addDeltas((to.x - from.x).toInt()).addDeltas((to.y - from.y).toInt()).addDeltas((to.z - from.z).toInt())
    }
    return path.build()
  }
}
