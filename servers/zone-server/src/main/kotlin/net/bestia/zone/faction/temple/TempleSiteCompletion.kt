package net.bestia.zone.faction.temple

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import net.bestia.zone.prop.ecs.construction.SiteCompletion
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** A finished temple site stops being a structure and becomes its Order's temple. */
@Component
class TempleSiteCompletion(
  private val sites: TempleSites,
) : SiteCompletion {

  override val kind = StaticEntityKind.TEMPLE_SITE

  override val writes: ComponentClassSet = TempleSites.RAISES

  override fun complete(world: World, siteEntityId: EntityId, site: ConstructionSite) {
    sites.stand(world, siteEntityId, site.structureId)
  }
}
