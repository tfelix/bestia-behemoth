package net.bestia.zone.master.bestia

import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.Position
import org.springframework.stereotype.Component

/** What this node sees of the bestias it simulates. Read on the tick. */
@Component
class BestiaSightings(
  private val activities: BestiaActivities,
) {

  fun of(world: World, masterId: Long): List<BestiaSighting> {
    val seen = ArrayList<BestiaSighting>()
    // A ghost is no part of this query: the node it mirrors answers for it.
    world.query(OwnedBestia::class, Position::class, Level::class).each { id ->
      val owned = get<OwnedBestia>()
      if (owned.masterId != masterId) return@each

      val job = world.get(id, AiAgent::class)?.memory?.get(BestiaDomain.MAIN_JOB) ?: BestiaJob.REST
      seen += BestiaSighting(
        playerBestiaId = owned.playerBestiaId,
        entityId = id,
        level = get<Level>().level,
        position = get<Position>().toVec3L(),
        activity = activities.of(world, id, job),
      )
    }

    return seen
  }
}
