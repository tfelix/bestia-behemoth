package net.bestia.zone.treasure.ecs

import io.mockk.mockk
import net.bestia.bus.contract.MapShape
import net.bestia.zone.cartography.marker.MapMarkers
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.treasure.TreasureMapRegistry
import net.bestia.zone.treasure.persistence.TreasureMapRecord
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TreasureMapMarkerSystemTest {

  private val maps = TreasureMapRegistry(mockk(relaxed = true))
  private val markers = MapMarkers { true }
  private val world = testWorld(systems = listOf(TreasureMapMarkerSystem(maps, markers)))

  @Test
  fun `a carried treasure map's circle is on its master's map alone, until the map leaves the bag`() {
    maps.put(TreasureMapRecord(itemInstanceId = 7L, cacheId = 1L, centreX = 500.0, centreY = 900.0, radius = 40.0))
    val bag = Inventory(mutableListOf(Inventory.Item(MAP_ITEM, 1, uniqueId = 7L, stackable = false)))
    world.createEntity { id ->
      add(id, Master(masterId = 3L))
      add(id, Account(accountId = 30L))
      add(id, bag)
    }

    world.tick(2f)
    val circle = markers.snapshot().markers.single()
    assertEquals(MapShape.Circle(500.0, 900.0, 40.0), circle.shape)
    assertEquals(3L, circle.masterId)

    bag.removeItemsIf { true }
    world.tick(2f)
    assertTrue(markers.snapshot().markers.isEmpty())
  }

  private companion object {
    const val MAP_ITEM = 22L
  }
}
