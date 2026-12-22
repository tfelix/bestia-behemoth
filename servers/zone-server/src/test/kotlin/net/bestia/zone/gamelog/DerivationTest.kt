package net.bestia.zone.gamelog

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

class DerivationTest {

  private fun derive(event: GameEvent): List<Derived> {
    return Derivation.of(StampedEvent(event, worldId = 1, happenedAt = Instant.EPOCH, day = 7))
  }

  @Test
  fun `a level between two milestones is only counted`() {
    val derived = derive(GameEvent(GameEventKind.LEVEL_UP, 5, amount = 26, detail = "WARRIOR"))

    assertEquals(
      listOf(
        Derived.Count(Tally.LEVEL, 5, Derivation.ONLY, 26),
        Derived.Count(Tally.PROFESSION, 5, "WARRIOR", 1),
      ),
      derived,
    )
  }

  @Test
  fun `a milestone level is a first for the world and for the profession`() {
    val firsts = derive(GameEvent(GameEventKind.LEVEL_UP, 5, amount = 25, detail = "WARRIOR")).filterIsInstance<Derived.First>()

    assertEquals(listOf("25", "WARRIOR/25"), firsts.map { it.subject })
  }

  @Test
  fun `infamy is counted apart from honor`() {
    assertEquals(
      listOf(Derived.Count(Tally.INFAMY, 5, Derivation.ONLY, 40)),
      derive(GameEvent(GameEventKind.HONOR, 5, amount = -40)),
    )
  }

  @Test
  fun `a captured stronghold belongs to the guild and names the day it was taken`() {
    val derived = derive(GameEvent(GameEventKind.STRONGHOLD_CAPTURED, null, subject = "3", detail = "2/Karst"))

    assertEquals(
      listOf(
        Derived.First(Highlight.STRONGHOLD_HELD, "2/3/7", 3, "Karst"),
        Derived.Count(Tally.STRONGHOLDS_TAKEN, 3, Derivation.ONLY, 1),
      ),
      derived,
    )
  }

  @Test
  fun `a temple is a first of its Order without a master behind it`() {
    assertEquals(
      listOf(Derived.First(Highlight.TEMPLE_BUILT, "CHAOS", Derivation.NOBODY)),
      derive(GameEvent(GameEventKind.TEMPLE_BUILT, null, subject = "CHAOS")),
    )
  }

  @Test
  fun `parcels count one by one, a craft counts once however much it made`() {
    assertEquals(
      listOf(Derived.Count(Tally.PARCELS, 5, Derivation.ONLY, 3)),
      derive(GameEvent(GameEventKind.PARCEL_DELIVERED, 5, amount = 3)),
    )
    assertEquals(
      listOf(Derived.Count(Tally.CRAFTED, 5, "9", 1)),
      derive(GameEvent(GameEventKind.CRAFT, 5, itemId = 9, amount = 400)),
    )
  }

  @Test
  fun `a moved item counts for nothing`() {
    assertEquals(emptyList<Derived>(), derive(GameEvent(GameEventKind.ITEM, 5, itemId = 1)))
  }
}
