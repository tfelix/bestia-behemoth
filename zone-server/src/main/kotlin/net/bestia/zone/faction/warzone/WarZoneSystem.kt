package net.bestia.zone.faction.warzone

import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.MapMarkerStyle
import net.bestia.bus.contract.MapShape
import net.bestia.zone.cartography.marker.MapMarkers
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component

/** Closes war zones that went quiet and puts the open ones on everybody's map. */
@Component
class WarZoneSystem(
  private val warZones: WarZones,
  private val markers: MapMarkers,
) : System {
  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(5f)

  override val reads: ComponentClassSet = emptySet()
  override val writes: ComponentClassSet = emptySet()

  private var versionPosted: Long? = null

  override fun update(world: World, deltaTime: Float) {
    warZones.closeExpired()
    val version = warZones.version
    if (version == versionPosted) {
      return
    }

    versionPosted = version
    markers.replaceLayer(LAYER, warZones.open.map(::markerOf))
  }

  private fun markerOf(zone: WarZones.WarZone): MapMarker {
    val metres = warZones.voxelSize
    val circle = MapShape.Circle(zone.centre.x * metres, zone.centre.y * metres, zone.radius * metres)

    return MapMarker("$LAYER:${zone.centre.x},${zone.centre.y}", MapMarkerStyle.WAR_ZONE, circle)
  }

  private companion object {
    const val LAYER = "war-zone"
  }
}
