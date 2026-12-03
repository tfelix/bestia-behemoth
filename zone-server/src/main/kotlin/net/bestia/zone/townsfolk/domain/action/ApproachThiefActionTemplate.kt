package net.bestia.zone.townsfolk.domain.action

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.MoveTo
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.battle.attack.BattleAttack
import net.bestia.zone.townsfolk.domain.TownsfolkDomain

/** Runs to where the thief was last seen, as close as a swing reaches. [GoToShelterActionTemplate]'s twin. */
class ApproachThiefActionTemplate(private val locomotion: Locomotion) : ActionTemplate {
  override val id = "approachThief"

  override fun ground(state: WorldState): List<Action> {
    val thiefAt = state.get(TownsfolkDomain.THIEF_POSITION) ?: return emptyList()
    val position = state.get(TownsfolkDomain.POSITION) ?: return emptyList()
    if (position.distance(thiefAt) <= BattleAttack.MELEE_REACH) return emptyList()

    return listOf(
      Action(
        name = "approachThief",
        effects = listOf(Effects.set(TownsfolkDomain.POSITION, thiefAt)),
        cost = { s -> (s.get(TownsfolkDomain.POSITION)?.distance(thiefAt) ?: Long.MAX_VALUE).toFloat() },
        behavior = { MoveTo(thiefAt, locomotion, arrivalRadius = BattleAttack.MELEE_REACH) },
      )
    )
  }
}
