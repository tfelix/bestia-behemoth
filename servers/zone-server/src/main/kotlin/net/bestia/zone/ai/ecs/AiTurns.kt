package net.bestia.zone.ai.ecs

import net.bestia.zone.ecs.core.EntityIds
import net.bestia.zone.ecs.core.Query
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component as SpringComponent

/**
 * Which agents any AI stage has to visit this tick, looked up once for all of them. Hardly one in ten is due on a
 * tick, and five stages each asking every creature of the world is most of what the AI costs in a full one.
 *
 * Used on the tick only, by stages that run one after another.
 */
@SpringComponent
class AiTurns {

  private val due = EntityIds()

  private var gatheredFor: World? = null
  private var gatheredAt = 0L

  /** Done by the first stage. */
  fun gather(world: World) {
    val tick = world.tickCount
    due.clear()
    world.query(AiAgent::class).each { id -> if (get<AiAgent>().nextTurnTick <= tick) due.add(id) }

    gatheredFor = world
    gatheredAt = tick
  }

  /** The agents due this tick; all of them where no first stage ran, as in a test of a single stage. */
  fun query(world: World): Query {
    val agents = world.query(AiAgent::class)
    val isGathered = gatheredFor === world && gatheredAt == world.tickCount

    return if (isGathered) agents.among(due) else agents
  }
}
