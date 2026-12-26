package net.bestia.zone.prop.bed

import io.mockk.mockk
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.emote.ecs.EmoteSystem
import net.bestia.zone.entity.ecs.Animation
import net.bestia.zone.entity.ecs.Animation.AnimationKind
import net.bestia.zone.entity.ecs.AnimationSMSG
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PropReach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class BedScriptTest {

  private val world = testWorld()
  private val script = BedScript(PropReach(mockk()))

  private val bed = world.createEntity { id -> add(id, Position.fromVec3(BED_AT)) }

  private fun sleeperAt(position: Vec3L) = world.createEntity { id ->
    add(id, Position.fromVec3(position))
    add(id, Animation())
  }

  private fun poseOf(id: Long): Pair<AnimationKind, Long?> {
    val animation = world.getOrThrow(id, Animation::class)
    return animation.currentAnimation to animation.onEntityId
  }

  @Test
  fun `a click lies down in the bed and everyone is told which one`() {
    val sleeper = sleeperAt(BESIDE_THE_BED)

    assertNull(script.onInteract(world, sleeper, bed))

    assertEquals(AnimationKind.LIE to bed, poseOf(sleeper))
    assertEquals(
      AnimationSMSG(sleeper, AnimationKind.LIE, onEntityId = bed),
      world.getOrThrow(sleeper, Animation::class).toEntityMessage(sleeper, removed = false),
    )
  }

  @Test
  fun `a second click gets up`() {
    val sleeper = sleeperAt(BESIDE_THE_BED)

    repeat(2) { script.onInteract(world, sleeper, bed) }

    assertEquals(AnimationKind.IDLE to null, poseOf(sleeper))
  }

  @Test
  fun `a body lying on the floor can move into the bed`() {
    val sleeper = sleeperAt(BESIDE_THE_BED)
    val animation = world.getOrThrow(sleeper, Animation::class)
    animation.startEmote(AnimationKind.LIE)
    animation.clearDirty()

    script.onInteract(world, sleeper, bed)

    assertEquals(AnimationKind.LIE to bed, poseOf(sleeper))
    assertEquals(true, animation.isDirty())
  }

  @Test
  fun `walking off gets up`() {
    val sleeper = sleeperAt(BESIDE_THE_BED)
    script.onInteract(world, sleeper, bed)

    world.add(sleeper, Path(mutableListOf(BED_AT)))
    EmoteSystem().update(world, 0.05f)

    assertEquals(AnimationKind.IDLE to null, poseOf(sleeper))
  }

  @Test
  fun `a body out of reach or on its way is refused`() {
    val farOff = sleeperAt(Vec3L(110, 100, 10))
    val walking = sleeperAt(BESIDE_THE_BED)
    world.add(walking, Path(mutableListOf(BED_AT)))

    assertEquals(OpError.TALK_OUT_OF_RANGE, script.onInteract(world, farOff, bed))
    assertEquals(OpError.EMOTE_NOT_NOW, script.onInteract(world, walking, bed))
    assertEquals(AnimationKind.IDLE to null, poseOf(walking))
  }

  private companion object {
    val BED_AT = Vec3L(100, 100, 10)
    val BESIDE_THE_BED = Vec3L(101, 100, 10)
  }
}
