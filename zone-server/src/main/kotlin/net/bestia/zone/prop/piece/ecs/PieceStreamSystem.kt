package net.bestia.zone.prop.piece.ecs

import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.prop.piece.PieceStream
import org.springframework.stereotype.Component as SpringComponent

/** Sends the tick's piece columns and deltas, last, so every hit and removal of the tick is in them. */
@SpringComponent
class PieceStreamSystem(
  private val stream: PieceStream,
) : System {
  override val phase = Phase.PERSIST

  override fun update(world: World, deltaTime: Float) {
    stream.flush()
  }
}
