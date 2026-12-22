package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.battle.attack.BattleAttack
import net.bestia.zone.battle.status.AttackSpeed
import net.bestia.zone.bestia.DefaultAttack

/** One attack a bestia can throw at a target from at most [range] tiles. [id] is what a log line calls it. */
sealed interface AttackDefinition {
  val id: String
  val range: Long
}

/**
 * An attack skill an AI profile lists. [skillId] is the `skills.yml` row `AiSkillCaster` casts, so it goes through
 * the same pipeline a player's does - range, mana, line of sight and script included.
 */
data class SkillAttack(
  override val id: String,
  override val range: Long,
  val skillId: Long,
) : AttackDefinition

/**
 * A shot from the ranged weapon a player's bestia holds, offered in place of the species' default attacks while
 * the quiver lasts. [baseAttackMotionMs] is the species' swing cadence, which the shot keeps.
 */
data class HeldWeaponShot(
  override val range: Long,
  val baseAttackMotionMs: Int,
) : AttackDefinition {
  override val id: String = "shot"
}

/**
 * What a bestia attacks with when it uses no skill: the species' [DefaultAttack] at the species' ASPD, never
 * authored in a profile.
 */
data class DefaultAttackDefinition(
  override val id: String,
  val attack: BattleAttack,
) : AttackDefinition {
  override val range: Long get() = attack.range

  companion object {
    fun of(defaultAttack: DefaultAttack, aspd: Int): List<DefaultAttackDefinition> {
      val motionMs = AttackSpeed.baseMotionMs(aspd)
      val melee = DefaultAttackDefinition("melee", BattleAttack.getBasicMeleeAttack(baseAttackMotionMs = motionMs))
      val ranged = DefaultAttackDefinition("ranged", BattleAttack.getBasicRangedAttack(baseAttackMotionMs = motionMs))

      return listOfNotNull(melee.takeIf { defaultAttack.melee }, ranged.takeIf { defaultAttack.ranged })
    }
  }
}
