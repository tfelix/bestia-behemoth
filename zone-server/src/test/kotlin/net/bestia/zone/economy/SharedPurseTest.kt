package net.bestia.zone.economy

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ItemHolder
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SharedPurseTest {

  private val inventory = mockk<InventoryService>(relaxed = true) {
    every { freeAmount(MASTER, BESTIA, COIN) } returns 30
    every { consumeAllFrom(MASTER, any()) } returns true
  }
  private val masters = mockk<MasterEntityResolver> { every { playedMasterEntityOf(any()) } returns null }
  private val purse = SharedPurse(inventory, mockk { every { coinItemId() } returns COIN }, masters, mockk(relaxed = true))

  @Test
  fun `a bestia spends its own coins first and its master's after them`() {
    assertTrue(purse.take(SharedPurse.Owner(MASTER, BESTIA), 50))

    verify { inventory.consumeAllFrom(MASTER, mapOf(ItemHolder.Bestia(BESTIA) to mapOf(COIN to 30), ItemHolder.Master to mapOf(COIN to 20))) }
  }

  @Test
  fun `a bestia that holds enough leaves its master's bag alone`() {
    purse.take(SharedPurse.Owner(MASTER, BESTIA), 20)

    verify { inventory.consumeAllFrom(MASTER, mapOf(ItemHolder.Bestia(BESTIA) to mapOf(COIN to 20))) }
  }

  @Test
  fun `a master without a bestia pays alone, and too little takes nothing`() {
    every { inventory.consumeAllFrom(MASTER, mapOf(ItemHolder.Master to mapOf(COIN to 500))) } returns false

    assertFalse(purse.take(SharedPurse.Owner(MASTER), 500))
  }

  @Test
  fun `earnings go into the bag of whoever earned them`() {
    purse.pay(SharedPurse.Owner(MASTER, BESTIA), 40)

    verify { inventory.grantToOwner(MASTER, BESTIA, COIN, 40) }
  }

  private companion object {
    const val COIN = 1L
    const val MASTER = 5L
    const val BESTIA = 77L
  }
}
