package net.bestia.zone.battle.ecs.skill

import io.mockk.mockk
import io.mockk.verify
import net.bestia.protocol.CastingComponentSmsgProto
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.casting.SkillExecutionService
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.skill.SkillArea
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import net.bestia.protocol.CastingComponentSmsgProto.CastOutcome
import kotlin.math.roundToInt
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.casting.ecs.CastingSystem

class CastingSystemTest {

  private val skillExecutionService = mockk<SkillExecutionService>(relaxed = true)
  private val sut = CastingSystem(skillExecutionService)
  private val world: EcsWorld = testWorld(systems = listOf(sut))

  private fun castingEntity(castTime: Float, target: EntityId = 99L): EntityId {
    return world.createEntity { id ->
      add(
        id, Casting(
          skillId = SKILL_ID,
          skillLevel = 3,
          targetEntityId = target,
          targetPosition = null,
          totalSeconds = castTime
        )
      )
    }
  }

  @Test
  fun `cast still running only counts down`() {
    val id = castingEntity(castTime = 2f)

    world.tick(0.5f)

    val casting = world.get(id, Casting::class)
    assertNotNull(casting)
    assertEquals(1.5f, casting!!.remainingSeconds, TOLERANCE)
    verify(exactly = 0) { skillExecutionService.execute(any(), any(), any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `elapsed cast removes the component and executes the skill`() {
    val id = castingEntity(castTime = 1f)

    world.tick(1.5f)

    assertFalse(world.has(id, Casting::class), "Casting component should be gone once the cast elapsed")
    verify(exactly = 1) {
      skillExecutionService.execute(
        world = world,
        casterId = id,
        skillId = SKILL_ID,
        skillLevel = 3,
        targetEntityId = 99L,
        targetPosition = null,
        tellCaster = true,
      )
    }
  }

  @Test
  fun `cast cancelled before it elapses never executes`() {
    val id = castingEntity(castTime = 2f)

    world.tick(0.5f)
    world.remove(id, Casting::class)
    world.tick(5f)

    assertFalse(world.has(id, Casting::class))
    verify(exactly = 0) { skillExecutionService.execute(any(), any(), any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `a fresh cast is dirty so the client is told the bar opened`() {
    val id = castingEntity(castTime = 3f)

    assertTrue(world.get(id, Casting::class)!!.isDirty())
  }

  @Test
  fun `ticking below the sync interval does not re-dirty the component`() {
    val id = castingEntity(castTime = 5f)
    val casting = world.get(id, Casting::class)!!
    casting.clearDirty()

    repeat(10) { world.tick(0.05f) }

    assertEquals(4.5f, casting.remainingSeconds, TOLERANCE, "the countdown still runs every tick")
    assertFalse(casting.isDirty(), "half a second of ticks must not produce half a second of packets")
  }

  @Test
  fun `crossing the sync interval re-dirties so the client bar stays corrected`() {
    val id = castingEntity(castTime = 5f)
    val casting = world.get(id, Casting::class)!!
    casting.clearDirty()

    repeat(20) { world.tick(0.05f) }

    assertTrue(casting.isDirty())
  }

  @Test
  fun `the tick a cast elapses on does not dirty - its removal ends the bar`() {
    val id = castingEntity(castTime = 1f)
    val casting = world.get(id, Casting::class)!!
    casting.clearDirty()

    world.tick(1f)

    assertFalse(world.has(id, Casting::class))
    // A heartbeat carrying remainingSeconds = 0 would make the client hide the bar a beat before
    // the removal arrives, so the elapsing tick deliberately stays clean.
    assertFalse(casting.isDirty())
  }

  @Test
  fun `ground targeted cast carries the position through to execution`() {
    val position = Vec3L(4, 0, 7)
    val id = world.createEntity { entityId ->
      add(
        entityId, Casting(
          skillId = SKILL_ID,
          skillLevel = 1,
          targetEntityId = null,
          targetPosition = position,
          totalSeconds = 1f
        )
      )
    }

    world.tick(1f)

    verify(exactly = 1) {
      skillExecutionService.execute(
        world = world,
        casterId = id,
        skillId = SKILL_ID,
        skillLevel = 1,
        targetEntityId = null,
        targetPosition = position,
        tellCaster = true,
      )
    }
  }

  @ParameterizedTest
  @ValueSource(floats = [0.5f, 1f, 1.5f, 2f, 3f, 5f])
  fun `a cast takes exactly its time in ticks`(castTime: Float) {
    val id = castingEntity(castTime)

    var ticks = 0
    while (world.has(id, Casting::class)) {
      world.tick(0.05f)
      ticks++
    }

    assertEquals((castTime * 20).roundToInt(), ticks)
  }

  @Test
  fun `time the engine skipped counts towards the cast`() {
    val id = castingEntity(castTime = 1f)

    world.tick(0.05f, skippedTime = 0.95f)

    assertFalse(world.has(id, Casting::class))
  }

  @Test
  fun `the end of a cast says whether it was finished or broken off`() {
    val finished = castingEntity(castTime = 1f)
    val brokenOff = castingEntity(castTime = 9f)
    val castings = listOf(finished, brokenOff).map { world.getOrThrow(it, Casting::class) }

    world.tick(1f)
    Casting.end(world, brokenOff)

    assertEquals(listOf(CastOutcome.CAST_COMPLETED, CastOutcome.CAST_INTERRUPTED), castings.map { it.outcome })
  }

  @Test
  fun `a cast tells where its area is aimed, and names no spot for one around the caster`() {
    val aimed = Vec3L(4, 5, 6)

    val storm = messageOf(SkillArea(tiles = 3, strayTiles = 3), aimed)
    val nova = messageOf(SkillArea(tiles = 2, aroundCaster = true), aimed)
    val craft = messageOf(area = null, aimed)

    assertEquals(SkillArea(tiles = 3, strayTiles = 3) to aimed, storm.area to storm.targetPosition)
    assertEquals(SkillArea(tiles = 2, aroundCaster = true) to null, nova.area to nova.targetPosition)
    assertEquals(null to null, craft.area to craft.targetPosition)
  }

  @Test
  fun `the wire carries the area and its spot, and leaves both out of a cast that hits none`() {
    val area = SkillArea(tiles = 3, strayTiles = 2, harmsPlayers = true)

    val storm = onWire(messageOf(area, Vec3L(4, 5, 6)))
    val craft = onWire(messageOf(area = null, Vec3L(4, 5, 6)))

    assertEquals(area.toProto(), storm.area)
    assertEquals(listOf(4L, 5L, 6L), storm.targetPosition.let { listOf(it.x, it.y, it.z) })
    assertFalse(craft.hasArea() || craft.hasTargetPosition())
  }

  private fun onWire(message: CastingComponentSMSG): CastingComponentSmsgProto.CastingComponentSMSG {
    val update = StateBatchSmsgProto.EntityUpdate.newBuilder()
    message.writeTo(update)

    return update.getComponents(0).casting
  }

  private fun messageOf(area: SkillArea?, aimed: Vec3L): CastingComponentSMSG {
    val casting = Casting(
      skillId = SKILL_ID, skillLevel = 1, targetEntityId = null, targetPosition = aimed, totalSeconds = 2f, area = area,
    )

    return casting.toEntityMessage(1L, removed = false) as CastingComponentSMSG
  }

  companion object {
    private const val SKILL_ID = 5L
    private const val TOLERANCE = 0.0001f
  }
}
