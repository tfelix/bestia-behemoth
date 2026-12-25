package net.bestia.zone.economy

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.persistence.AsyncJobExecutor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.dao.CannotAcquireLockException

class CoinPaymentsTest {

  private val world = testWorld()
  private val buyer = world.createEntity { id -> add(id, Inventory(mutableListOf(Inventory.Item(COIN, amount = 100)))) }

  private val inventoryService = mockk<InventoryService>(relaxed = true) {
    every { consumeAll(any(), any(), any()) } returns true
  }
  private val reserve = mockk<WorldReserve>(relaxed = true)
  private val jobs = ArrayDeque<() -> Unit>()
  private val payments = CoinPayments(
    inventoryService, mockk { every { coinItemId() } returns COIN }, reserve, world,
    mockk<AsyncJobExecutor> { every { submit(any(), any()) } answers { jobs += secondArg<() -> Unit>() } },
  )

  private val goods = listOf(ObtainItemIntent.CreateItemIntent(SALT, 2))

  @Test
  fun `goods are handed over only once the database took the coins`() {
    assertTrue(buy())
    assertEquals(60, coinsHeld())
    assertNull(grants())

    runJobs()

    assertEquals(goods, grants())
    verify { reserve.charge(-40.0, CoinSource.TEMPLE) }
  }

  @Test
  fun `a payment the database refuses gives the coins back and hands nothing over`() {
    every { inventoryService.consumeAll(any(), any(), any()) } returns false

    buy()
    runJobs()

    assertEquals(100, coinsHeld())
    assertNull(grants())
    verify(exactly = 0) { reserve.charge(any(), any()) }
  }

  @Test
  fun `a buyer who left in between gets the goods into the saved bag`() {
    buy()
    world.destroy(buyer)

    runJobs()

    verify { inventoryService.grantToMaster(MASTER, SALT, 2) }
  }

  @Test
  fun `a lost lock race is tried again before a service comes free`() {
    every { inventoryService.consumeAll(any(), any(), any()) } throws CannotAcquireLockException("deadlock") andThen true

    payments.pay(world, buyer, MASTER, coins = 40, CoinSource.REPAIR)
    runJobs()

    verify { reserve.charge(-40.0, CoinSource.REPAIR) }
  }

  @Test
  fun `a bag that is short pays nothing`() {
    assertFalse(payments.buy(world, buyer, MASTER, coins = 101, CoinSource.TEMPLE, goods))

    assertEquals(100, coinsHeld())
    assertTrue(jobs.isEmpty())
  }

  private fun buy(): Boolean {
    return payments.buy(world, buyer, MASTER, coins = 40, CoinSource.TEMPLE, goods)
  }

  private fun runJobs() {
    while (jobs.isNotEmpty()) jobs.removeFirst().invoke()
  }

  private fun coinsHeld(): Int {
    return world.get(buyer, Inventory::class)!!.getItems().sumOf { it.amount }
  }

  private fun grants(): List<ObtainItemIntent.CreateItemIntent>? {
    return world.get(buyer, ObtainItemIntent.CreateItemsIntent::class)?.grants
  }

  private companion object {
    const val COIN = 1L
    const val SALT = 2L
    const val MASTER = 9L
  }
}
