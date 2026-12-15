package net.bestia.zone.townsfolk.domain.action

import net.bestia.zone.ai.bt.leaves.Sleep
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.action.Posture
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.precondition.Precondition
import net.bestia.zone.ai.core.state.HourWindow
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.aoi.ActivePlayerAOIService
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.townsfolk.domain.TownsfolkDomain
import net.bestia.zone.townsfolk.ecs.IndoorRegistry
import net.bestia.zone.townsfolk.ecs.Townsfolk

/**
 * Goes to bed in one's own house, and stops existing there while nobody is about to see it.
 *
 * Their home is their bed, inside, so reaching it is reaching the room. A town asleep costs [IndoorRegistry] a
 * map entry per person rather than an entity, an agent and a place in every AI wave; but a player standing in
 * the house would watch the person vanish, so within [WATCH_RADIUS] of a player they sleep in the bed instead,
 * as the posture already says.
 *
 * Grounds only for somebody with a real house. A person a GM dropped at a bare coordinate has no house to go
 * into, and `SleepAtHomeActionTemplate` covers them instead - the two never compete, because exactly one of them
 * grounds.
 */
class EnterHomeActionTemplate(
  private val indoors: IndoorRegistry,
  /** Who could see them go. Without it nobody is ever watching, as in the tests that build a domain by hand. */
  private val players: ActivePlayerAOIService? = null,
) : ActionTemplate {
  override val id = "enterHome"

  override fun ground(state: WorldState): List<Action> {
    state.get(TownsfolkDomain.HOME_BUILDING) ?: return emptyList()
    val bed = state.get(TownsfolkDomain.HOME_POSITION) ?: return emptyList()
    val until = TownsfolkDomain.restHoursOf(state.get(TownsfolkDomain.OCCUPATION))

    return listOf(
      Action(
        name = "enterHome",
        preconditions = listOf(Precondition { TownsfolkDomain.isAtHome(it) }),
        // The same claims sleeping makes, because the same thing happens: the night is spent and they are
        // rested at the end of it.
        effects = listOf(
          Effects.set(TownsfolkDomain.TIREDNESS, 5),
          Effects.set(TownsfolkDomain.RESTED, true),
          Effects.set(TownsfolkDomain.INDOORS, true),
        ),
        cost = { 2f },
        posture = Posture.SLEEPING,
        behavior = { GoIndoors(bed, until, indoors, players, SleepAtHomeActionTemplate.sleepUntilMorning()) },
      )
    )
  }

  companion object {
    /** Further than a player inside the house, or at its door, could see across it. */
    const val WATCH_RADIUS = 24L
  }
}

/**
 * Records where somebody went and takes them off the map, or, with a player near enough to see it, sleeps [watched]
 * through the night in their bed instead.
 *
 * Decided once, on the first tick, so a player walking up halfway through a night does not wake anybody.
 *
 * FAILURE without a [Townsfolk] marker, because there would be nothing to write down and the entity would
 * be destroyed with no way to bring it back. Nothing that can reach this leaf lacks one - the template
 * needs a house, and only the settlement spawner gives anybody a house - but the two facts live in
 * different files and a silent vanishing is not the failure to have.
 */
class GoIndoors(
  private val bed: Vec3L,
  private val until: HourWindow,
  private val indoors: IndoorRegistry,
  private val players: ActivePlayerAOIService?,
  private val watched: Sleep,
) : BtNode {

  private var isWatched: Boolean? = null

  override fun tick(context: BtContext): Status {
    val seen = isWatched ?: (players?.anyWithinHorizontal(bed.x, bed.y, EnterHomeActionTemplate.WATCH_RADIUS) == true)
      .also { isWatched = it }
    if (seen) return watched.tick(context)

    val who = context.world.get(context.entityId, Townsfolk::class) ?: return Status.FAILURE
    val offset = context.memory.get(TownsfolkDomain.DAY_OFFSET_MINUTES) ?: 0

    indoors.enter(who.identity, bed, until, offset)
    context.world.destroy(context.entityId)

    return Status.SUCCESS
  }

  override fun toString(): String {
    return "GoIndoors(until $until)"
  }
}
