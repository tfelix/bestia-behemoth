package net.bestia.zone.postal.courier

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ai.domain.bestia.MailRun
import net.bestia.zone.ai.domain.bestia.WorkArea
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.postal.office.PostOffices
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BestiaMailRunsTest {

  private val world = testWorld()
  private val home = Vec3L(100, 100, 0)
  private val couriers = mockk<CourierService> { every { destinationOfSack(any()) } returns null }
  private val offices = mockk<PostOffices> {
    every { openOffices() } returns listOf(PostOffices.Office(ASHFEN, "Ashfen", 2), PostOffices.Office(IRONHILL, "Ironhill", 2))
    every { doorOf(ASHFEN) } returns Vec3L(110, 100, 0)
    every { doorOf(IRONHILL) } returns Vec3L(5_000, 100, 0)
  }
  private val templates = mockk<ItemTemplateRegistry> { every { idOf(CourierService.MAIL_SACK) } returns SACK }
  private val runs = BestiaMailRuns(couriers, offices, templates, mockk(), mockk())
  private val area = WorkArea(home, radius = 50)

  @Test
  fun `a courier without sacks goes to the office in its area`() {
    assertEquals(MailRun(ASHFEN, Vec3L(110, 100, 0), delivers = false), runs.runFor(world, bestia(), area))
  }

  @Test
  fun `a courier with a sack goes to the sack's office, however far`() {
    every { couriers.destinationOfSack(555L) } returns IRONHILL

    val run = runs.runFor(world, bestia(Inventory.Item(SACK, 1, uniqueId = 555L, stackable = false)), area)

    assertEquals(MailRun(IRONHILL, Vec3L(5_000, 100, 0), delivers = true), run)
  }

  @Test
  fun `no office in its area is no work`() {
    assertNull(runs.runFor(world, bestia(), WorkArea(Vec3L(9_000, 9_000, 0), radius = 50)))
  }

  private fun bestia(vararg items: Inventory.Item): Long {
    return world.createEntity { id ->
      add(id, OwnedBestia(masterId = 8L, playerBestiaId = 31L))
      add(id, Inventory(items.toMutableList()))
    }
  }

  private companion object {
    const val SACK = 105L
    const val ASHFEN = 1
    const val IRONHILL = 2
  }
}
