package net.bestia.zone.ai.domain.bestia.action

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.sequence
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.MailCourier
import net.bestia.zone.ai.domain.bestia.MailRun
import net.bestia.zone.travel.JourneyService

/**
 * Runs the mail, grounding [BestiaDomain.Goals.RUN_MAIL]: travels to the office its sacks go to and hands them in,
 * or to the office in its area and takes sacks there. Long ways go as journeys, along the roads.
 */
class RunMailActionTemplate(
  private val locomotion: Locomotion,
  private val journeys: JourneyService?,
  private val mail: MailCourier,
) : ActionTemplate {
  override val id = "runMail"

  override fun ground(state: WorldState): List<Action> {
    val position = state.get(BestiaDomain.POSITION) ?: return emptyList()

    return state.get(BestiaDomain.MAIL_RUNS).orEmpty().map { run ->
      Action(
        name = "runMail(${run.office}, ${if (run.delivers) "deliver" else "take"})",
        effects = listOf(Effects.set(BestiaDomain.MAIL_RAN, true)),
        cost = { run.at.distance(position).toFloat() + 1f },
        behavior = {
          sequence {
            +CarrierWork.goTo(run.at, locomotion, journeys)
            +AtCounter(run, mail)
          }
        },
      )
    }
  }

  /** Once at the office. What comes of it is the post's business; the sense sees the bag change. */
  private class AtCounter(private val run: MailRun, private val mail: MailCourier) : BtNode {
    override fun tick(context: BtContext): Status {
      mail.work(context.world, context.entityId, run)
      return Status.SUCCESS
    }

    override fun toString(): String = "AtCounter(${run.office})"
  }
}
