package net.bestia.zone.townsfolk.conversation

import net.bestia.zone.ai.core.state.CommonKeys
import net.bestia.zone.ai.ecs.AiPipelineFixture
import net.bestia.zone.ai.ecs.Listening
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Facing
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Somebody out for a stroll who is talked to, through the real AI and movement. */
class ListeningSystemTest {

  private val ai = AiPipelineFixture()
  private val sut = ListeningSystem()

  private val townsperson = ai.spawnMob("townsfolk_commoner", HOME)

  @Test
  fun `a walking townsperson stops, faces the player and stays`() {
    val player = talkWhileItWalks()
    ai.tick(ONE_STEP_TICKS)
    val stoodAt = ai.positionOf(townsperson)

    ai.tick(TEN_SECONDS_TICKS)
    sut.update(ai.world, STEP)

    assertEquals(stoodAt, ai.positionOf(townsperson))
    val facing = ai.world.getOrThrow(townsperson, Facing::class)
    assertFalse(facing.isBehind(stoodAt, ai.positionOf(player)))
  }

  @Test
  fun `it walks on once the talk is over`() {
    val player = talkWhileItWalks()
    ai.tick(ONE_STEP_TICKS)

    Attention.release(ai.world, townsperson, player)

    ai.tickUntil(describe = { "it never walked on" }) { isWalking() }
  }

  @Test
  fun `one of two players leaving does not end the talk of the other`() {
    val first = talkWhileItWalks()
    val second = ai.spawnPlayer(ai.positionOf(townsperson))
    Attention.give(ai.world, townsperson, second)

    Attention.release(ai.world, townsperson, first)
    assertTrue(isListening())

    Attention.release(ai.world, townsperson, second)
    assertFalse(isListening())
  }

  @Test
  fun `a player who walks away or leaves the world is not waited for`() {
    val walker = talkWhileItWalks()
    ai.teleport(walker, HOME.copy(x = HOME.x + 60))
    sut.update(ai.world, STEP)
    assertFalse(isListening())

    val leaver = ai.spawnPlayer(ai.positionOf(townsperson))
    Attention.give(ai.world, townsperson, leaver)
    ai.world.destroy(leaver)
    sut.update(ai.world, STEP)
    assertFalse(isListening())
  }

  @Test
  fun `a player who says nothing more is waited for only so long`() {
    talkWhileItWalks()

    sut.update(ai.world, Attention.PATIENCE_SECONDS - 1)
    assertTrue(isListening())

    sut.update(ai.world, 2f)
    assertFalse(isListening())
  }

  @Test
  fun `danger ends the talk`() {
    talkWhileItWalks()
    ai.agentOf(townsperson).memory.set(CommonKeys.IS_AGGRO, true)

    sut.update(ai.world, STEP)

    assertFalse(isListening())
  }

  private fun talkWhileItWalks(): EntityId {
    ai.world.add(townsperson, Facing())
    ai.tickUntil(describe = { "it never went for a walk" }) { isWalking() }
    val player = ai.spawnPlayer(ai.positionOf(townsperson).let { it.copy(x = it.x - 4) })
    Attention.give(ai.world, townsperson, player)

    return player
  }

  private fun isWalking(): Boolean {
    return (ai.world.get(townsperson, Path::class)?.remainingSteps ?: 0) > 1
  }

  private fun isListening(): Boolean {
    return ai.world.has(townsperson, Listening::class)
  }

  private companion object {
    val HOME = Vec3L(100, 100, 0)
    const val STEP = 0.5f
    const val ONE_STEP_TICKS = 20
    const val TEN_SECONDS_TICKS = 200
  }
}
