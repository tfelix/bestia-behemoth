package net.bestia.zone.cards.match

import net.bestia.zone.cards.CardsConfig
import org.junit.jupiter.api.Test
import kotlin.test.assertNull

class CardTableLoaderTest {

  @Test
  fun `card matches switched off load no module`() {
    assertNull(CardTableLoader(CardsConfig(matchesEnabled = false)).table)
  }
}
