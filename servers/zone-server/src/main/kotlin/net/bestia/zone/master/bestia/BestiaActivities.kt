package net.bestia.zone.master.bestia

import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.ai.ecs.GoalActivity
import net.bestia.zone.ai.ecs.PlayerControlled
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.crafting.RecipeRegistry
import net.bestia.zone.crafting.station.StationPause
import net.bestia.zone.crafting.station.StationWork
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.station.WorkAssignment
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * What a bestia in the world is doing now, for its status line in the game and the web client. Read on the tick
 * or inside a world lease: the structure registry and station progress belong to the tick thread.
 */
@Component
class BestiaActivities(
  private val structures: PlayerStructureRegistry,
  private val recipes: RecipeRegistry,
  private val items: ItemTemplateRegistry,
  private val work: StationWork,
) {

  fun of(world: World, entityId: EntityId, job: BestiaJob): BestiaActivity? {
    val agent = world.get(entityId, AiAgent::class) ?: return null
    val goal = agent.currentGoal?.name
    val workplace = world.get(entityId, WorkAssignment::class)?.let { structures.of(it.structureId) }

    // Self-care, fighting and hauling break off the work; anything else at a workplace is the work itself.
    GoalActivity.ofGoal(goal)?.let { return BestiaActivity(it.name) }
    if (workplace != null) return atWorkplace(workplace)

    val isDriven = world.has(entityId, PlayerControlled::class)
    val idleKind = if (isDriven) "CONTROLLED" else idleKindOf(job, agent)
    return BestiaActivity(idleKind, pause = agent.memory.get(BestiaDomain.STOPPED_FOR)?.name)
  }

  /** Standing by is a guard's work, and a follower's while its master plays. */
  private fun idleKindOf(job: BestiaJob, agent: AiAgent): String {
    return when {
      job == BestiaJob.GUARD -> "GUARDING"
      job == BestiaJob.FOLLOW && agent.memory.get(BestiaDomain.MASTER_AT_PLAY) == true -> GoalActivity.FOLLOWING.name
      job == BestiaJob.GATHER && agent.memory.get(BestiaDomain.GATHERABLES)?.isEmpty() == true -> "NOTHING_TO_GATHER"
      else -> "IDLE"
    }
  }

  private fun atWorkplace(station: StructureEntry): BestiaActivity {
    if (station.kind == StaticEntityKind.MINING_SHAFT) return BestiaActivity("MINING", station = station.kind.name)

    val entry = station.queue.firstOrNull()
    val output = entry?.let { recipes.of(it.recipeId)?.output }
    val pause = work.peek(station.id)?.pause?.takeIf { it != StationPause.NONE }

    return BestiaActivity(
      kind = "CRAFTING",
      item = output?.let { items.identifierOf(it.itemId) },
      done = entry?.done,
      total = entry?.amount,
      station = station.kind.name,
      pause = pause?.name,
    )
  }

  companion object {
    val READS: ComponentClassSet = setOf(AiAgent::class, WorkAssignment::class, PlayerControlled::class)
  }
}
