package net.bestia.zone.blackboard

import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component

/** The entity an owned bestia is in the world now, if it is out of storage. Off the tick: it reads the database. */
@Component
class BestiaEntities(
  private val playerBestias: PlayerBestiaRepository,
  private val world: WorldView,
) {

  fun liveEntityOf(playerBestiaId: PlayerBestiaId): EntityId? {
    // Taken at every spawn and kept after it: the entity may be gone, or reused by something else.
    val entityId = playerBestias.findByIdOrNull(playerBestiaId)?.entityId ?: return null

    return entityId.takeIf { world.read { get(it, OwnedBestia::class)?.playerBestiaId == playerBestiaId } }
  }

  /** What the bestia is called: the name its master gave it, or its species. */
  fun nameOf(playerBestiaId: PlayerBestiaId): String {
    val row = playerBestias.findByIdOrNull(playerBestiaId) ?: return ""

    return row.name ?: row.bestia.identifier
  }
}
