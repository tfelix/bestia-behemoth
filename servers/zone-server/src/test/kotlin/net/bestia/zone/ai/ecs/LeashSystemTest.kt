package net.bestia.zone.ai.ecs

import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.core.state.CommonKeys
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.RemovalReason
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LeashSystemTest {

  private val statusEffects = mockk<StatusEffectService>(relaxed = true)
  private val world = testWorld(systems = listOf(LeashSystem(statusEffects)))
  private val memory = Blackboard().apply {
    set(CommonKeys.HOME_POSITION, Vec3L(0, 0, 0), Blackboard.PERMANENT)
    set(CommonKeys.WANDER_RADIUS, 20, Blackboard.PERMANENT)
    set(CommonKeys.TARGET_ID, 99)
  }
  private val boss = world.createEntity { id ->
    add(id, Position(0, 0, 0))
    add(id, AiAgent("boss", "boss", goals = emptyList(), actionResolver = mockk(), memory = memory))
    add(id, Leash())
  }

  private fun standAt(x: Long) {
    world.getOrThrow(boss, Position::class).x = x
    world.tick(0.5f)
  }

  @Test
  fun `a fight that leads it too far from home ends, and nobody can harm it on its way back`() {
    standAt(Leash.BOSS_TILES)
    assertNull(memory.get(BestiaDomain.BREAKING_OFF))

    standAt(Leash.BOSS_TILES + 1)
    assertEquals(true, memory.get(BestiaDomain.BREAKING_OFF))
    verify { statusEffects.applyEffect(world, boss, StatusEffectId.INVULNERABLE, 1) }

    standAt(60)
    assertEquals(true, memory.get(BestiaDomain.BREAKING_OFF), "it goes all the way")

    standAt(20)
    assertNull(memory.get(BestiaDomain.BREAKING_OFF))
    verify { statusEffects.removeEffect(world, boss, StatusEffectId.INVULNERABLE.id, RemovalReason.EXPIRED) }
  }

  @Test
  fun `one that finds no way home can be fought again after a minute`() {
    standAt(500)
    memory.remove(CommonKeys.TARGET_ID)

    repeat(110) { world.tick(0.5f) }
    assertEquals(true, memory.get(BestiaDomain.BREAKING_OFF))

    repeat(20) { world.tick(0.5f) }
    assertNull(memory.get(BestiaDomain.BREAKING_OFF))
  }

  @Test
  fun `one that is far from home without a fight just walks back`() {
    memory.remove(CommonKeys.TARGET_ID)

    standAt(500)

    assertNull(memory.get(BestiaDomain.BREAKING_OFF))
  }
}
