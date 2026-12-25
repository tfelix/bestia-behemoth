package net.bestia.zone.emote.ecs

import net.bestia.zone.battle.ecs.skill.Casting
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Animation
import net.bestia.zone.entity.ecs.Animation.AnimationKind
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.Emoting
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EmoteSystemTest {

  private val world = testWorld(systems = listOf(EmoteSystem()))

  private fun emoting(kind: AnimationKind): EntityId {
    return world.createEntity { id -> add(id, Animation()) }.also { Emoting.startEmote(world, it, kind) }
  }

  private fun pickingUp(): EntityId {
    return world.createEntity { id -> add(id, Animation()) }.also { Emoting.startPickUp(world, it) }
  }

  private fun poseOf(id: EntityId) = world.getOrThrow(id, Animation::class).currentAnimation

  @Test
  fun `a once emote ends when its hold runs out`() {
    val id = emoting(AnimationKind.CHEER)

    world.tick(AnimationKind.CHEER.holdSeconds / 2)
    assertEquals(AnimationKind.CHEER, poseOf(id))

    world.tick(AnimationKind.CHEER.holdSeconds)
    assertEquals(AnimationKind.IDLE, poseOf(id))
  }

  @Test
  fun `a lasting emote holds until something interrupts it`() {
    val id = emoting(AnimationKind.SIT)

    repeat(10) { world.tick(1f) }
    assertEquals(AnimationKind.SIT, poseOf(id))

    world.add(id, Path(mutableListOf(Vec3L(1, 0, 0))))
    world.tick(0.05f)
    assertEquals(AnimationKind.IDLE, poseOf(id))
  }

  @Test
  fun `casting and dying stand the entity up`() {
    val caster = emoting(AnimationKind.LIE)
    world.add(caster, Casting(skillId = 1L, skillLevel = 1, targetEntityId = 0L, targetPosition = null, totalSeconds = 1f))
    val corpse = emoting(AnimationKind.SIT)
    world.add(corpse, Dead())

    world.tick(0.05f)

    assertEquals(AnimationKind.IDLE, poseOf(caster))
    assertEquals(AnimationKind.IDLE, poseOf(corpse))
  }

  @Test
  fun `a pickup is held like a once emote and a step ends it early`() {
    val picker = pickingUp()
    val walker = pickingUp()
    world.add(walker, Path(mutableListOf(Vec3L(1, 0, 0))))

    world.tick(AnimationKind.PICK_UP.holdSeconds / 2)
    assertEquals(AnimationKind.PICK_UP, poseOf(picker))
    assertEquals(AnimationKind.IDLE, poseOf(walker))

    world.tick(AnimationKind.PICK_UP.holdSeconds)
    assertEquals(AnimationKind.IDLE, poseOf(picker))
  }

  @Test
  fun `the marker stays as long as the pose, whoever ends it`() {
    val sitter = emoting(AnimationKind.SIT)
    world.tick(0.05f)
    assertTrue(world.has(sitter, Emoting::class))

    world.getOrThrow(sitter, Animation::class).endEmote()
    world.tick(0.05f)

    assertFalse(world.has(sitter, Emoting::class))
  }

  @Test
  fun `the AI's sleep is not an emote and is left alone`() {
    val sleeper = world.createEntity { id -> add(id, Animation(AnimationKind.SLEEP)) }
    world.add(sleeper, Path(mutableListOf(Vec3L(1, 0, 0))))

    world.tick(5f)

    assertEquals(AnimationKind.SLEEP, poseOf(sleeper))
  }
}
