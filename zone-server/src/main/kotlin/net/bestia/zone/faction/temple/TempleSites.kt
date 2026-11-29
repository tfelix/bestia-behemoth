package net.bestia.zone.faction.temple

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/**
 * The temple sites the Orders build. A site is a player structure, so the construction slice stores and restores
 * it; this keeps it its Order's and lets it crumble when nobody works on it. Tick thread only.
 */
@Component
class TempleSites(
  private val temples: TempleRegistry,
  private val placement: TemplePlacement,
  private val structures: PlayerStructureRegistry,
  private val worldService: WorldService,
  private val config: FactionConfig,
  private val clock: Clock = Clock.systemUTC(),
) {

  /** A Cornerstone just went down at [siteId]: the site is its builder's Order's from now on. */
  fun found(world: World, builder: EntityId, siteId: EntityId) {
    val faction = world.get(builder, FactionMembership::class)?.faction ?: return
    val masterId = world.get(builder, Master::class)?.masterId ?: return
    val structureId = world.get(siteId, PlayerStructureIdentity::class)?.structureId ?: return
    val at = structures.of(structureId)?.position ?: return
    val province = placement.provinceOf(at) ?: return

    world.add(siteId, FactionOwned(faction))
    val now = clock.instant()
    temples.put(Temple(structureId, faction, province, at, masterId, now, now))
    LOG.info { "Master $masterId laid a Cornerstone of $faction at $at in province $province" }
  }

  /** Boot only, after the construction sites are back: a site's Order is not part of the structure row. */
  fun restoreOwners(world: World) {
    for (temple in temples.all()) {
      siteEntityOf(world, temple.siteStructureId)?.let { world.add(it, FactionOwned(temple.faction)) }
    }
  }

  /** A site that was destroyed, or that nobody worked on for too long, is gone. */
  fun expire(world: World) {
    val now = clock.instant()
    val idleLimit = Duration.ofHours(config.temples.siteIdleHours)

    for (temple in temples.all().toList()) {
      val structure = structures.of(temple.siteStructureId)
      val siteId = structure?.let { siteEntityOf(world, it.id) }
      val isWorked = siteId?.let { world.get(it, ConstructionSite::class)?.active } == true

      when {
        isWorked -> temples.put(temple.copy(siteWorkedAt = now))
        structure != null && temple.siteWorkedAt.plus(idleLimit) > now -> Unit
        else -> crumble(world, temple, siteId)
      }
    }
  }

  private fun crumble(world: World, temple: Temple, siteId: EntityId?) {
    siteId?.let(world::destroy)
    structures.of(temple.siteStructureId)?.let { structure ->
      val chunkSize = worldService.config.chunkSize.toLong()
      structures.remove(structure.id, Math.floorDiv(structure.position.x, chunkSize).toInt(), Math.floorDiv(structure.position.y, chunkSize).toInt())
    }
    temples.remove(temple)
    LOG.info { "The temple site of ${temple.faction} at ${temple.at} crumbled away" }
  }

  private fun siteEntityOf(world: World, structureId: Long): EntityId? {
    var found: EntityId? = null
    world.each(ConstructionSite::class) { id, site -> if (site.structureId == structureId) found = id }

    return found
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
