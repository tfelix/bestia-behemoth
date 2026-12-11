package net.bestia.zone.cluster

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.EntityPersister
import net.bestia.zone.persistence.Rehydration
import kotlin.test.Test
import kotlin.test.assertEquals

class CellLoadOrderTest {

  private val cells = CellSet.Of(setOf(0))
  private val order = ArrayList<String>()

  @Test
  fun `the ground comes first, then places, then saved entities, then what is put onto them`() {
    val persister = mockk<EntityPersister> {
      every { loadsAtStartup } returns true
      every { read(cells) } returns Rehydration { order.add("entities") }
    }
    // Given out of order: Spring promises none.
    val loaders = listOf(
      loader(CellLoadStage.AFTER_ENTITIES, "effects"),
      loader(CellLoadStage.PLACES, "water"),
      loader(CellLoadStage.TERRAIN, "terrain"),
    )

    CellLoad(listOf(persister), loaders).read(cells).into(testWorld())

    assertEquals(listOf("terrain", "water", "entities", "effects"), order)
  }

  private fun loader(stage: CellLoadStage, name: String): CellLoader {
    return object : CellLoader {
      override val stage = stage

      override fun read(cells: CellSet): Rehydration {
        return Rehydration { order.add(name) }
      }
    }
  }
}
