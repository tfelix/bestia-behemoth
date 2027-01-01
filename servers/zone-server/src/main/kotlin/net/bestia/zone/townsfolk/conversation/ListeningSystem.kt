package net.bestia.zone.townsfolk.conversation

import net.bestia.zone.ai.core.state.CommonKeys
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.ai.ecs.Listening
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Facing
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.townsfolk.domain.TownsfolkDomain
import net.bestia.zone.util.EntityId
import net.bestia.zone.weather.EnvironmentalExposureSystem
import org.springframework.stereotype.Component

/** Keeps whoever is talked to facing the player, and lets them go once the player left or there is danger. */
@Component
class ListeningSystem : System {
  override val phase = Phase.UPKEEP
  override val after = setOf(EnvironmentalExposureSystem::class)
  override val schedule: Schedule = Schedule.EverySeconds(STEP_SECONDS)

  override val reads: ComponentClassSet = setOf(Position::class, Dead::class, AiAgent::class)
  override val writes: ComponentClassSet = setOf(Listening::class, Facing::class)

  override fun update(world: World, deltaTime: Float) {
    world.query(Listening::class, Position::class).each { id ->
      val patience = get<Listening>().patience
      val at = get<Position>().toVec3L()

      patience.replaceAll { _, left -> left - deltaTime }
      patience.entries.removeIf { (actor, left) -> left <= 0f || !isInEarshot(world, actor, at) }

      if (patience.isEmpty() || isInDanger(world, id)) {
        world.remove(id, Listening::class)
        return@each
      }

      val talker = patience.maxBy { it.value }.key
      world.get(talker, Position::class)?.let { world.get(id, Facing::class)?.turnTowards(at, it.toVec3L()) }
    }
  }

  private fun isInEarshot(world: World, actor: EntityId, at: Vec3L): Boolean {
    val position = world.get(actor, Position::class) ?: return false
    return !world.has(actor, Dead::class) && position.toVec3L().distance(at) <= EARSHOT_TILES
  }

  /** Not [CommonKeys.ENEMY_IN_SIGHT]: perception sets it for every player in sight, the talker included. */
  private fun isInDanger(world: World, id: EntityId): Boolean {
    if (world.has(id, Dead::class)) return true
    val memory = world.get(id, AiAgent::class)?.memory ?: return false

    return memory.get(CommonKeys.IS_AGGRO) == true ||
      memory.get(TownsfolkDomain.THREAT_POSITION) != null ||
      memory.get(TownsfolkDomain.THIEF_ID) != null
  }

  private companion object {
    const val STEP_SECONDS = 0.5f

    /** Past the talk range, so a talk begun at its edge is not over at once. The client closes its window here too. */
    const val EARSHOT_TILES = TalkService.MAX_TALK_RANGE + 2
  }
}
