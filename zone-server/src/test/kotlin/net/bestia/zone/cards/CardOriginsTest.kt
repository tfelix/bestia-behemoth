package net.bestia.zone.cards

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.zone.cards.persistence.CardOrigin
import net.bestia.zone.cards.persistence.CardOriginRepository
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.ecs.CopyOrigin
import net.bestia.zone.item.ecs.ItemOrigins
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CardOriginsTest {

  private val world = testWorld()
  private val master = world.createEntity { id -> add(id, Master(masterId = 7, name = "Ayla")) }

  private val saved = mutableListOf<CardOrigin>()
  private val repository = mockk<CardOriginRepository>(relaxed = true) {
    every { saveAll(any<Iterable<CardOrigin>>()) } answers { saved += firstArg<Iterable<CardOrigin>>(); saved }
  }
  private val items = mockk<ItemTemplateRegistry> {
    every { templateOf(CARD) } returns template(CARD, cardSpecies = "wolf")
    every { templateOf(APPLE) } returns template(APPLE)
  }
  private val worldService = mockk<WorldService> { every { record.name } returns "Genesis" }
  private val asyncJobs = mockk<AsyncJobExecutor> {
    val job = slot<() -> Unit>()
    every { submit(any(), capture(job)) } answers { job.captured() }
  }
  private val masters = mockk<MasterEntityResolver> { every { masterEntityOf(world, master) } returns master }
  private val now = Instant.parse("2026-12-10T12:00:00Z")
  private val clock = mockk<Clock> { every { instant() } returns now }

  private val origins = CardOrigins(repository, items, worldService, asyncJobs, masters, clock)

  @Test
  fun `a fresh card copy keeps where, when and by whom it was found`() {
    origins.minted(world, master, CARD, listOf(101L, 102L))

    val expected = CopyOrigin("Genesis", "Ayla", now)
    assertEquals(expected, ItemOrigins.originOf(101L))
    assertEquals(expected, origins.of(102L))
    assertEquals(listOf(101L, 102L), saved.map { it.itemInstanceId })
  }

  @Test
  fun `an item that is no card gets no origin`() {
    origins.minted(world, master, APPLE, listOf(201L))

    assertNull(origins.of(201L))
    verify(exactly = 0) { repository.saveAll(any<Iterable<CardOrigin>>()) }
  }

  @Test
  fun `a destroyed card forgets its origin`() {
    origins.minted(world, master, CARD, listOf(301L))

    CardOriginInstanceDependents(repository, origins).deleteFor(listOf(301L))

    assertNull(origins.of(301L))
  }

  private fun template(id: Long, cardSpecies: String? = null) =
    ItemTemplateRegistry.Template(
      id = id, baseLevel = 1, weight = 1, stackable = false, maxDurability = 0, material = ItemMaterial.PAPER,
      cardSpecies = cardSpecies,
    )

  private companion object {
    const val CARD = 840L
    const val APPLE = 1L
  }
}
