package net.bestia.zone.skill

import net.bestia.protocol.SkillAreaProto
import net.bestia.zone.skill.persistence.Skill
import kotlin.math.roundToInt

/** The ground a cast touches, as the client marks it while the skill is aimed and cast. */
data class SkillArea(
  /** Tiles in every direction from the centre one, so 1 is the 3x3 around it. */
  val tiles: Int,
  /** Tiles past those a stray strike, like a meteor's, may still reach. */
  val strayTiles: Int = 0,
  /** Centred on the caster rather than on the aimed tile. */
  val aroundCaster: Boolean = false,
  /** Hurts players and their bestias too, the caster's own aside. A player's area usually spares every one of them. */
  val harmsPlayers: Boolean = false,
) {

  fun toProto(): SkillAreaProto.SkillArea {
    return SkillAreaProto.SkillArea.newBuilder()
      .setTiles(tiles)
      .setStrayTiles(strayTiles)
      .setAroundCaster(aroundCaster)
      .setHarmsPlayers(harmsPlayers)
      .build()
  }

  companion object {
    /** The catalogue's area, or null for a skill whose row has none. */
    fun of(skill: Skill): SkillArea? {
      val radius = skill.aoeRadius ?: return null

      return SkillArea(radius.roundToInt(), aroundCaster = skill.mechanics.selfCentred)
    }
  }
}
