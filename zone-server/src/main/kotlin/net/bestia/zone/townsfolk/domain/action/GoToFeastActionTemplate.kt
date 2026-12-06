package net.bestia.zone.townsfolk.domain.action

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.MoveTo
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.townsfolk.domain.TownsfolkDomain

/** Walks to where the town feasts. Grounds from anywhere, for [GoToGatheringActionTemplate]'s reason. */
class GoToFeastActionTemplate(private val locomotion: Locomotion) : ActionTemplate {
  override val id = "goToFeast"

  override fun ground(state: WorldState): List<Action> {
    val spot = state.get(TownsfolkDomain.FEAST_POSITION) ?: return emptyList()

    return listOf(
      Action(
        name = "goToFeast",
        effects = listOf(Effects.set(TownsfolkDomain.POSITION, spot)),
        cost = { s -> (s.get(TownsfolkDomain.POSITION)?.distance(spot) ?: Long.MAX_VALUE).toFloat() },
        behavior = { MoveTo(spot, locomotion, arrivalRadius = TownsfolkDomain.DOORSTEP_RADIUS) },
      )
    )
  }
}
