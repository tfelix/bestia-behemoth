package net.bestia.zone.treasure.ecs

import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.MapMarkerStyle
import net.bestia.zone.cartography.marker.MapMarkers
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.LightSourceSystem
import net.bestia.zone.treasure.TreasureMapRegistry
import org.springframework.stereotype.Component

/**
 * Puts the circle of every treasure map a master carries on that master's map alone. A master who goes offline keeps
 * the circles of the bag they left with, so the app still shows them.
 */
@Component
class TreasureMapMarkerSystem(
  private val maps: TreasureMapRegistry,
  private val markers: MapMarkers,
) : System {
  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(2f)
  override val after = setOf(LightSourceSystem::class)

  override val reads: ComponentClassSet = setOf(Master::class, Account::class, Inventory::class)
  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    world.query(Master::class, Account::class, Inventory::class).each { _ ->
      val masterId = get<Master>().masterId
      val accountId = get<Account>().accountId
      val layer = layerOf(masterId)

      val circles = get<Inventory>().getItems().filter { it.uniqueId != 0L }.mapNotNull { item ->
        val circle = maps.circleOf(item.uniqueId) ?: return@mapNotNull null
        MapMarker("$layer:${item.uniqueId}", MapMarkerStyle.TREASURE, circle, masterId = masterId, accountId = accountId)
      }
      markers.replaceLayer(layer, circles)
    }
  }

  private fun layerOf(masterId: Long): String {
    return "treasure-$masterId"
  }
}
