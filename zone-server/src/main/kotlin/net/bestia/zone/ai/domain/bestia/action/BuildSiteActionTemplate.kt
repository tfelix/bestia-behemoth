package net.bestia.zone.ai.domain.bestia.action

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.MoveTo
import net.bestia.zone.ai.bt.sequence
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.OpenSite
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.ecs.construction.Building
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import net.bestia.zone.prop.ecs.construction.SiteWorkers
import net.bestia.zone.util.EntityId

/**
 * Walks to one of its master's construction sites and works on it until it stands, grounding
 * [BestiaDomain.Goals.BUILD]. The work itself is `ConstructionSystem`'s, as for a master who builds.
 */
class BuildSiteActionTemplate(private val locomotion: Locomotion) : ActionTemplate {
  override val id = "buildSite"

  override fun ground(state: WorldState): List<Action> {
    val position = state.get(BestiaDomain.POSITION) ?: return emptyList()

    return state.get(BestiaDomain.OPEN_SITES).orEmpty().map { site ->
      Action(
        name = "buildSite(${site.structureId})",
        effects = listOf(Effects.set(BestiaDomain.BUILT, true)),
        cost = { site.position.distance(position).toFloat() + 1f },
        behavior = {
          sequence {
            +MoveTo(site.position, locomotion, arrivalRadius = REACH)
            +WorkOn(site)
          }
        },
      )
    }
  }

  /** Running while the site stands unfinished. It ends when the site does, finished or torn down. */
  private class WorkOn(private val site: OpenSite) : BtNode {

    override fun tick(context: BtContext): Status {
      if (!isStanding(context, site.siteEntityId)) return Status.SUCCESS
      if (!SiteWorkers.mayWork(context.world, context.entityId, site.siteEntityId)) return Status.FAILURE

      if (context.world.get(context.entityId, Building::class)?.siteEntityId != site.siteEntityId) {
        context.world.add(context.entityId, Building(site.siteEntityId))
        context.memory.set(BestiaDomain.BUILDS_STRUCTURE, site.structureId, BestiaDomain.BUILDS_STRUCTURE.retain)
      }

      return Status.RUNNING
    }

    private fun isStanding(context: BtContext, siteId: EntityId): Boolean {
      return context.world.isAlive(siteId) && context.world.has(siteId, ConstructionSite::class)
    }

    override fun toString(): String = "WorkOn(${site.structureId})"
  }

  companion object {
    /** Inside the reach to build, with a tile to spare for the site's own footprint. */
    private const val REACH = PlayerStructureService.RANGE_TILES - 1

    val READS: ComponentClassSet = setOf(ConstructionSite::class) + SiteWorkers.READS

    val WRITES: ComponentClassSet = setOf(Building::class)
  }
}
