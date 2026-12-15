package net.bestia.zone.treasure

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/**
 * A destroyed relic is lost again where the chronicle first left it, so the race for it can start anew. An
 * artifact the chronicle left in no site is gone for good.
 */
@Component
class LostRelics(
  private val worldService: WorldService,
  private val chronicle: LivingChronicle,
  private val caches: TreasureCacheRegistry,
  private val world: WorldView,
) {

  /** Joins the caller's transaction. */
  fun lose(artifact: Int) {
    val generated = worldService.generated.world.chronicle
    val site = generated.artifacts.getOrNull(artifact)?.restingSite?.let { generated.sites.getOrNull(it) }
    val actors = listOfNotNull(Actor(ActorType.ARTIFACT, artifact), site?.let { Actor(ActorType.SITE, it.index) })
    chronicle.record(EventKind.ARTIFACT_LOST, actors)

    if (site != null) {
      // The registry of dug caches lives on the tick.
      afterCommit { world.post { caches.reburyRelic(artifact, site.position.x, site.position.y) } }
    }
  }
}
