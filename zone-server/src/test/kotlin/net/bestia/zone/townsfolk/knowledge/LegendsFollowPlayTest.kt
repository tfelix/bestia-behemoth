package net.bestia.zone.townsfolk.knowledge

import net.bestia.worldgen.core.EventKind
import net.bestia.zone.chronicle.BossFatesInPlay
import net.bestia.zone.world.GeneratedWorlds
import net.bestia.zone.world.ReadsLargeWorlds
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** A world boss's legend tells what play did to it, at its old place and under its old topic. */
@ReadsLargeWorlds
class LegendsFollowPlayTest {

  private val chronicle = GeneratedWorlds.of(GeneratedWorlds.SEEDS.first()).world.chronicle
  private val monster = chronicle.monsters.first()

  private fun legendOf(fate: BossFatesInPlay.Fate?): LegendKnowledge.Subject {
    return LegendKnowledge.subjectsOf(chronicle) { if (it == monster.index) fate else null }
      .first { it.slots[HistoryKnowledge.SLOT_MONSTER] != null && it.position == chronicle.sites[monster.site].position }
  }

  @Test
  fun `a boss brought down in play is told as brought down, naming who did it`() {
    val before = legendOf(null)
    val after = legendOf(BossFatesInPlay.Fate(EventKind.MONSTER_SLAIN, by = "Ayla"))

    assertEquals(LegendKind.BROUGHT_DOWN, after.kind)
    assertEquals(Knowledge.Slot.Name("Ayla"), after.slots[LegendKnowledge.SLOT_SLAYER])
    assertEquals(before.index, after.index, "the legend keeps its topic")
    assertEquals(chronicle.presentYear, after.year)
  }

  @Test
  fun `a caught boss is brought down too, and a freed one walks out of its seal`() {
    assertEquals(LegendKind.BROUGHT_DOWN, legendOf(BossFatesInPlay.Fate(EventKind.MONSTER_CAUGHT, by = null)).kind)
    assertEquals(LegendKind.BROKEN_SEAL, legendOf(BossFatesInPlay.Fate(EventKind.MONSTER_AWOKE, by = null)).kind)
    assertEquals(LegendKind.SEAL, legendOf(BossFatesInPlay.Fate(EventKind.MONSTER_SEALED, by = null)).kind)
  }

  @Test
  fun `every legend kind has its phrasing`() {
    val catalogue = HistoryLineCatalogue().also { it.load() }

    for (kind in LegendKind.entries) {
      assertEquals(true, catalogue.of(kind).variants >= 1, "$kind has no phrasing")
    }
  }
}
