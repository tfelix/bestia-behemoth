package net.bestia.zone.cards.match

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class EloTest {

  @Test
  fun `equal masters move half of K`() {
    assertEquals(1016, Elo.next(1000, 1000, score = 1.0))
    assertEquals(984, Elo.next(1000, 1000, score = 0.0))
    assertEquals(1000, Elo.next(1000, 1000, score = 0.5))
  }

  @Test
  fun `beating a stronger master gains more`() {
    assertEquals(1029, Elo.next(1000, 1400, score = 1.0))
    assertEquals(1003, Elo.next(1000, 600, score = 1.0))
  }
}
