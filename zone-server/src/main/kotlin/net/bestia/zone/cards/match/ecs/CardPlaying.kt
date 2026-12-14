package net.bestia.zone.cards.match.ecs

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.geometry.Vec3L

/**
 * Marks a master who sits at a card table. Server-only: the board learns everything from the match messages. What
 * lives here is what the tick thread needs to end a match that is left behind.
 *
 * [table] is the spot between the two masters when the match started.
 */
data class CardPlaying(
  val matchId: Long,
  val table: Vec3L,
) : Component
