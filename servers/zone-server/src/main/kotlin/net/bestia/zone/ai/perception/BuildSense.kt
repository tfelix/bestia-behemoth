package net.bestia.zone.ai.perception

import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.OpenSite
import net.bestia.zone.ai.domain.bestia.StructureRepairs
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.bestia.diary.BestiaNews
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.ecs.construction.Building
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import net.bestia.zone.prop.ecs.construction.SiteWorkers
import org.springframework.stereotype.Component

/**
 * Notices a builder's work: its master's construction sites in its build area, nearest first, else the buildings
 * there it may repair, and a site it worked on that is now finished, which goes into the diary.
 */
@Component
class BuildSense(
  private val structures: PlayerStructureRegistry,
  private val news: BestiaNews,
  private val repairs: StructureRepairs = StructureRepairs.NONE,
) : Sense {

  override val name = "build"

  override val intervalSeconds = 2f

  override val reads: ComponentClassSet =
    setOf(OwnedBestia::class, ConstructionSite::class, Building::class) + SiteWorkers.READS + repairs.reads

  override fun sense(context: SenseContext) {
    val area = context.recall(BestiaDomain.BUILD_AREA) ?: return
    val owned = context.world.get(context.entityId, OwnedBestia::class) ?: return

    tellIfFinished(context, owned)

    val sites = ArrayList<OpenSite>()
    context.world.each(ConstructionSite::class) { siteId, site ->
      val at = context.world.get(siteId, Position::class)?.toVec3L() ?: return@each
      val mine = site.ownerMasterId == owned.masterId && area.contains(at)
      if (mine && SiteWorkers.mayWork(context.world, context.entityId, siteId)) {
        sites += OpenSite(siteId, site.structureId, at)
      }
    }
    context.remember(BestiaDomain.OPEN_SITES, sites.sortedBy { it.position.distance(context.position) })

    // Sites first: a repair is only looked for, at the cost of a pass over the buildings, once none is left.
    val givenUp = context.recall(BestiaDomain.GIVEN_UP_REPAIRS).orEmpty()
    val toRepair = if (sites.isEmpty()) repairs.damagedIn(context.world, context.entityId, area) else emptyList()
    context.remember(
      BestiaDomain.OPEN_REPAIRS,
      toRepair.filter { it.structureId !in givenUp }.sortedBy { it.position.distance(context.position) },
    )
  }

  /** Tells once that the site it worked on stands finished rather than torn down. */
  private fun tellIfFinished(context: SenseContext, owned: OwnedBestia) {
    val working = context.world.get(context.entityId, Building::class)
      ?.let { context.world.get(it.siteEntityId, ConstructionSite::class)?.structureId }
    if (working != null) {
      context.remember(BestiaDomain.BUILDS_STRUCTURE, working)
      return
    }

    val worked = context.recall(BestiaDomain.BUILDS_STRUCTURE) ?: return
    context.forget(BestiaDomain.BUILDS_STRUCTURE)
    val finished = structures.of(worked)?.takeIf { !it.isUnderConstruction } ?: return
    news.tell(
      BestiaHappened(this, owned.masterId, owned.playerBestiaId, BestiaHappened.Kind.BUILT, place = finished.kind.name)
    )
  }
}
