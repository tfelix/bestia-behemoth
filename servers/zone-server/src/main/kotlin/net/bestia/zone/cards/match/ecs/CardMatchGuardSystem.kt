package net.bestia.zone.cards.match.ecs

import net.bestia.zone.battle.ecs.status.InCombat
import net.bestia.zone.cards.match.CardMatchEndSMSG
import net.bestia.zone.cards.match.CardMatchService
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import org.springframework.stereotype.Component as SpringComponent

/**
 * Ends a card match when a master at the table is attacked or walks away from it. A sweep, like the trade's range
 * check: a match is played face to face for its whole length.
 */
@SpringComponent
class CardMatchGuardSystem(
  private val matches: CardMatchService,
) : System {
  override val phase = Phase.UPKEEP

  override val schedule: Schedule = Schedule.EverySeconds(0.5f)
  override val reads: ComponentClassSet = setOf(CardPlaying::class, Position::class, InCombat::class)

  /** Nothing: ending a match writes the rating, so [CardMatchService] does it on a worker. */
  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    world.query(CardPlaying::class).each { entityId ->
      val playing = get<CardPlaying>()

      // An attack is nobody's fault at the table, so the match ends without a result.
      if (world.has(entityId, InCombat::class)) {
        matches.abortAsync(playing.matchId, entityId, CardMatchEndSMSG.Reason.ATTACKED)
        return@each
      }

      // Read through the world rather than joined: an entity without a position would drop out of the query.
      val position = world.get(entityId, Position::class)?.toVec3L()
      if (position == null || position.distance(playing.table) > CardMatchService.MAX_RANGE) {
        matches.forfeitAsync(playing.matchId, entityId, CardMatchEndSMSG.Reason.WALKED_AWAY)
      }
    }
  }
}
