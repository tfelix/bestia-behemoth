package net.bestia.zone.economy.census

import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.scenarios.BestiaNoSocketScenario
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals

class PlayerCoinQueriesTest : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var queries: PlayerCoinQueries

  @Autowired
  private lateinit var commodities: CommodityItems

  @Autowired
  private lateinit var inventoryService: InventoryService

  @Test
  fun `coin granted into a bag is counted`() {
    val coin = commodities.coinItemId()!!
    val master = testData.itemTestMasterIds.first()
    val before = queries.coinsHeld(coin)

    inventoryService.grantToOwner(master, null, coin, GRANTED)
    try {
      assertEquals(before + GRANTED, queries.coinsHeld(coin))
    } finally {
      inventoryService.consumeAll(master, listOf(coin to GRANTED))
    }
  }

  private companion object {
    const val GRANTED = 25
  }
}
