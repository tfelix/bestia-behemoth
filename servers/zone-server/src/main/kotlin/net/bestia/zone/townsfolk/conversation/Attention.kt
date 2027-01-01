package net.bestia.zone.townsfolk.conversation

import net.bestia.zone.ai.ecs.Listening
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.update
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.util.EntityId

/** Has somebody stand still for whoever talks to them. Ended by the player, or by [ListeningSystem]. Tick thread. */
object Attention {

  /** How long a speaker waits for the next word. A player who leaves the window open must not hold them for ever. */
  const val PATIENCE_SECONDS = 120f

  fun give(world: World, speaker: EntityId, actor: EntityId) {
    if (!world.isAlive(speaker)) return

    world.update(speaker, { Listening() }) { it.patience[actor] = PATIENCE_SECONDS }
    world.get(speaker, Path::class)?.endAfterStep()
  }

  fun release(world: World, speaker: EntityId, actor: EntityId) {
    val listening = world.get(speaker, Listening::class) ?: return
    listening.patience.remove(actor)
    if (listening.patience.isEmpty()) world.remove(speaker, Listening::class)
  }
}
