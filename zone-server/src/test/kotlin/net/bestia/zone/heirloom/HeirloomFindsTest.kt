package net.bestia.zone.heirloom

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.heirloom.persistence.HeirloomCopyRepository
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HeirloomFindsTest {

  private val heirloom = Heirloom(
    site = 4, order = 1, at = Vec2d(0.0, 0.0), settlement = 2, household = 9, ancestorSeed = 3L, cause = null, house = null,
  )
  private val heirlooms = mockk<Heirlooms> { every { at(heirloom.remains) } returns heirloom }
  private val itemRegistry = mockk<ItemTemplateRegistry> { every { idOf(any()) } returns ITEM }
  private val items = HeirloomItems(
    mockk<WorldService>(), mockk<HeirloomCopyRepository>(relaxed = true), itemRegistry, mockk<AsyncJobExecutor>(relaxed = true),
  )
  private val world = testWorld()
  private val master = world.createEntity { id -> add(id, Master(MASTER)) }

  private fun finds(seeking: Boolean) = HeirloomFinds(heirlooms, items, listOf(HeirloomSeekers { _, _, _ -> seeking }))

  @Test
  fun `a master who looks for it finds a copy of their own`() {
    finds(seeking = true).search(world, master, heirloom.remains)

    val copy = world.get(master, CreateItemsIntent::class)!!.grants.single()
    assertEquals(ITEM, copy.itemId)
    assertEquals(heirloom.site to heirloom.order, items.remainsOf(copy.freshId))
  }

  @Test
  fun `anybody else finds bones`() {
    finds(seeking = false).search(world, master, heirloom.remains)

    assertNull(world.get(master, CreateItemsIntent::class))
  }

  @Test
  fun `a master who still carries one finds no second`() {
    items.copyFor(MASTER, heirloom)

    finds(seeking = true).search(world, master, heirloom.remains)

    assertNull(world.get(master, CreateItemsIntent::class))
  }

  @Test
  fun `a master who lost theirs finds another`() {
    val lost = items.copyFor(MASTER, heirloom)!!.freshId
    items.forget(listOf(lost))

    finds(seeking = true).search(world, master, heirloom.remains)

    assertEquals(1, world.get(master, CreateItemsIntent::class)!!.grants.size)
  }

  private companion object {
    const val MASTER = 77L
    const val ITEM = 823L
  }
}
