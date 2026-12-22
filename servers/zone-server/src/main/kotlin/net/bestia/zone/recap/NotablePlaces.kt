package net.bestia.zone.recap

import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.core.SiteKind
import net.bestia.worldgen.core.SiteRecord
import net.bestia.zone.gamelog.PlaceKind
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import kotlin.math.hypot

/** The ruins, named graves and battlefields the history left in this world. */
@Component
class NotablePlaces(private val worldService: WorldService) {

  /** @param name the town that lay or fought there, or who is buried there */
  data class Place(
    val site: Int,
    val kind: PlaceKind,
    val name: String?,
    val east: Double,
    val north: Double,
    val reach: Double,
  )

  @Volatile
  private var cached: List<Place>? = null

  fun at(east: Double, north: Double): List<Place> {
    return all().filter { hypot(it.east - east, it.north - north) <= it.reach }
  }

  private fun all(): List<Place> {
    cached?.let { return it }
    val chronicle = worldService.generated.world.chronicle
    return chronicle.sites.mapNotNull { placeOf(chronicle, it) }.also { cached = it }
  }

  private fun placeOf(chronicle: Chronicle, site: SiteRecord): Place? {
    val kind = when (site.kind) {
      SiteKind.RUIN, SiteKind.ASH_RUIN -> PlaceKind.RUIN
      SiteKind.BATTLEFIELD -> PlaceKind.BATTLEFIELD
      SiteKind.TOMB -> PlaceKind.GRAVE
      else -> return null
    }
    val name = when (kind) {
      PlaceKind.GRAVE -> ChronicleNames.figureOf(chronicle, site.figure) ?: return null
      else -> ChronicleNames.placeOf(chronicle, site.settlement)
    }
    return Place(site.index, kind, name, site.position.x, site.position.y, maxOf(site.radius, NEAREST_REACH_METRES))
  }

  @EventListener
  fun onWorldRecreated(event: WorldRecreatedEvent) {
    cached = null
  }

  private companion object {
    /** A tomb is only as wide as its doorway, and a master passing by has found it. */
    const val NEAREST_REACH_METRES = 25.0
  }
}
