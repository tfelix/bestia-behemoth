package net.bestia.zone.cartography.marker

import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.MapMarkerStyle
import net.bestia.bus.contract.MapShape
import net.bestia.zone.battle.ProtectedZones
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Each standing ward stone's field on the map, so players see where nobody can harm them. */
@Component
class WardFieldMarkers(
  private val markers: MapMarkers,
) {

  private val fields = HashMap<EntityId, MapMarker>()

  @Synchronized
  fun onStoneRaised(stone: EntityId, eastMetres: Double, northMetres: Double) {
    val field = MapShape.Circle(eastMetres, northMetres, ProtectedZones.FIELD_RADIUS_METRES.toDouble())
    fields[stone] = MapMarker("$LAYER:$stone", MapMarkerStyle.PROTECTED_ZONE, field, fogged = true)
    markers.replaceLayer(LAYER, fields.values.toList())
  }

  /** On every destroy in the world; only a stone changes anything. */
  @Synchronized
  fun onEntityDestroyed(entity: EntityId) {
    if (fields.remove(entity) != null) {
      markers.replaceLayer(LAYER, fields.values.toList())
    }
  }

  private companion object {
    const val LAYER = "ward"
  }
}
