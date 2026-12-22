package net.bestia.zone.movement

import kotlin.math.ceil

/** How far a player's client may have walked ahead of the server: it starts at the click, a round trip before the answer. */
object ClientLead {

  /** Covers a slow round trip and the tick that answers it. */
  private const val SECONDS = 0.4f

  fun tilesAt(speed: Float): Int {
    return ceil(speed * SECONDS).toInt()
  }
}
