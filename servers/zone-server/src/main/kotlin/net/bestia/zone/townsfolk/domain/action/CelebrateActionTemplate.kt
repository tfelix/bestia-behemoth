package net.bestia.zone.townsfolk.domain.action

import net.bestia.zone.ai.bt.UntilHour
import net.bestia.zone.ai.bt.leaves.StandStill
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.precondition.Precondition
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.townsfolk.domain.TownsfolkDomain

/** Keeps the feast until its hours end, [MingleActionTemplate]'s shape against the feast hours. */
class CelebrateActionTemplate : ActionTemplate {
  override val id = "celebrate"

  override fun ground(state: WorldState): List<Action> {
    val today = state.get(TownsfolkDomain.DAY_INDEX) ?: return emptyList()

    return listOf(
      Action(
        name = "celebrate",
        preconditions = listOf(Precondition { TownsfolkDomain.isAtFeast(it) }),
        effects = listOf(Effects.set(TownsfolkDomain.CELEBRATED_ON_DAY, today)),
        cost = { 3f },
        behavior = { UntilHour(TownsfolkDomain.FEAST_HOURS, StandStill) },
      )
    )
  }
}
