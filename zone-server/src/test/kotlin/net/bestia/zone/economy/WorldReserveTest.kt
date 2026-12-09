package net.bestia.zone.economy

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.economy.persistence.WorldTreasury
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class WorldReserveTest {

  private val store = FakeStore()
  private val money = mockk<WorldMoneySupply> { every { reserveAtCreation } returns OPENING }
  private val worldService = mockk<WorldService> {
    every { record.shapeVersion } returns 1L
    every { record.pipelineVersion } returns 1L
  }

  private val queued = ArrayDeque<() -> Unit>()
  private var queueIsFull = false
  private val jobs = mockk<AsyncJobExecutor> {
    every { trySubmit(any(), any()) } answers {
      if (!queueIsFull) queued.add(secondArg())
      !queueIsFull
    }
  }

  private val first = node()

  @Test
  fun `two nodes that charge at once both count`() {
    val second = node()

    first.charge(100.0, CoinSource.MINT)
    second.charge(30.0, CoinSource.MINT)
    saveAll(first, second)

    assertEquals(OPENING - 130.0, store.row!!.reserve)
  }

  @Test
  fun `a node learns from its save what another node charged`() {
    val second = node()
    second.charge(30.0, CoinSource.MINT)
    saveAll(second)

    first.charge(100.0, CoinSource.MINT)
    saveAll(first)
    first.flush()

    assertEquals(OPENING - 130.0, first.available())
  }

  @Test
  fun `a charge made while a save is on its way is kept`() {
    first.charge(100.0, CoinSource.MINT)
    first.flush()
    first.charge(5.0, CoinSource.MINT)
    runQueued()
    first.flush()

    assertEquals(OPENING - 105.0, first.available())
    runQueued()
    assertEquals(OPENING - 105.0, store.row!!.reserve)
  }

  @Test
  fun `a save that fails is made again`() {
    first.charge(100.0, CoinSource.MINT)
    store.failNextAdd = true
    saveAll(first)

    saveAll(first)

    assertEquals(OPENING - 100.0, store.row!!.reserve)
    assertEquals(OPENING - 100.0, first.available())
  }

  @Test
  fun `a change the full queue dropped goes with the next save`() {
    first.charge(100.0, CoinSource.MINT)
    queueIsFull = true
    first.flush()
    queueIsFull = false

    saveAll(first)

    assertEquals(OPENING - 100.0, store.row!!.reserve)
  }

  @Test
  fun `minted gold is added to what other nodes minted`() {
    val second = node()

    first.mint(goldValue = 10.0, struck = 8.0)
    second.mint(goldValue = 20.0, struck = 16.0)
    saveAll(first, second)

    assertEquals(30.0, store.row!!.goldReleased)
    assertEquals(OPENING + 6.0, store.row!!.reserve)
  }

  @Test
  fun `the day the towns were balanced through is stored`() {
    first.balancedThroughDay = 12.0
    saveAll(first)

    assertEquals(12.0, store.row!!.balancedThroughDay)
  }

  /** A node that found the stored reserve at boot. The first one writes the opening row. */
  private fun node(): WorldReserve {
    val reserve = WorldReserve(money, store, worldService, jobs)
    reserve.load()
    saveAll(reserve)

    return reserve
  }

  private fun saveAll(vararg nodes: WorldReserve) {
    nodes.forEach { it.flush() }
    runQueued()
  }

  private fun runQueued() {
    while (queued.isNotEmpty()) queued.removeFirst().invoke()
  }

  private class FakeStore : ReserveStore {

    var row: WorldTreasury? = null
    var failNextAdd = false

    override fun find(): WorldTreasury? {
      return row
    }

    override fun deleteAll() {
      row = null
    }

    override fun overwrite(row: WorldTreasury) {
      this.row = row
    }

    override fun add(reserve: Double, goldReleased: Double, balancedThroughDay: Double?): ReserveStore.Totals {
      if (failNextAdd) {
        failNextAdd = false
        throw IllegalStateException("database is away")
      }
      val stored = row!!
      stored.reserve += reserve
      stored.goldReleased += goldReleased
      if (balancedThroughDay != null) stored.balancedThroughDay = balancedThroughDay

      return ReserveStore.Totals(stored.reserve, stored.goldReleased)
    }
  }

  private companion object {
    const val OPENING = 1_000.0
  }
}
