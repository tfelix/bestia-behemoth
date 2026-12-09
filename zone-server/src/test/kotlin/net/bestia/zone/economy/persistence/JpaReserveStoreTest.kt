package net.bestia.zone.economy.persistence

import net.bestia.zone.economy.ReserveStore
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals

@SpringBootTest
@ActiveProfiles("no-socket", "test")
class JpaReserveStoreTest {

  @Autowired
  private lateinit var store: JpaReserveStore

  @Test
  fun `adding changes the stored sums and returns them`() {
    // The zone writes its row on the first economy sweep, which may not have run yet.
    val before = store.find() ?: WorldTreasury(reserve = 100.0).also(store::overwrite)

    val after = store.add(reserve = -25.0, goldReleased = 4.0, balancedThroughDay = 7.0)

    assertEquals(ReserveStore.Totals(before.reserve - 25.0, before.goldReleased + 4.0), after)
    assertEquals(7.0, store.find()!!.balancedThroughDay)
    // The context's reserve is shared with other tests of this JVM, which count on its sums.
    store.add(reserve = 25.0, goldReleased = -4.0, balancedThroughDay = before.balancedThroughDay)
  }
}
