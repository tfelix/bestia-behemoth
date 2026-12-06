package net.bestia.zone.guild.skill

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.StatusValues
import net.bestia.zone.ecs.core.testWorld
import kotlin.test.Test
import kotlin.test.assertEquals

/** The status effects the guild buff skills apply: what each changes, and for how long. */
class GuildSkillEffectsTest {

  private val world = testWorld()
  private val member = world.createEntity { }

  @Test
  fun `Emergency Move makes a member a quarter faster for ten seconds`() {
    val effect = EmergencyMoveEffect()
    val context = recalc()

    effect.apply(world, member, context, level = 1, sourceEntityId = null)

    assertEquals(12.5f, context.speed)
    assertEquals(10.0, effect.durationSeconds(1))
  }

  @Test
  fun `Battle Orders adds 5 STR, DEX and INT for three minutes`() {
    val effect = BattleOrdersEffect()
    val context = recalc()

    effect.apply(world, member, context, level = 1, sourceEntityId = null)

    assertEquals(listOf(6, 6, 6), listOf(context.strength, context.dexterity, context.intelligence))
    assertEquals(1, context.vitality)
    assertEquals(180.0, effect.durationSeconds(1))
  }

  @Test
  fun `Guild Regeneration adds 50 percent regeneration of every pool per level`() {
    val effect = GuildRegenerationEffect()

    for (level in 1..3) {
      val context = recalc()

      effect.apply(world, member, context, level, sourceEntityId = null)

      val percent = 50 * level
      assertEquals(
        listOf(percent, percent, percent),
        listOf(context.hpRegen.percent, context.manaRegen.percent, context.staminaRegen.percent),
      )
    }
    assertEquals(60.0, effect.durationSeconds(3))
  }

  private fun recalc(): StatusValueRecalcContext {
    return StatusValueRecalcContext(StatusValues(1, 1, 1, 1, 1, 1), baseSpeed = 10f)
  }
}
