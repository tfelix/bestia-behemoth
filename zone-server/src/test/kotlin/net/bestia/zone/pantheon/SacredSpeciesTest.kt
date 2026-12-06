package net.bestia.zone.pantheon

import net.bestia.zone.battle.BestiaKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SacredSpeciesTest {

  @Test
  fun `picks a species of the sacred kind that has dens near the town`() {
    val dens = listOf(
      SacredSpecies.Den(1, BestiaKind.BEAST, 1_000.0, 0.0),
      SacredSpecies.Den(2, BestiaKind.BIRD, 500.0, 0.0),
      SacredSpecies.Den(3, BestiaKind.BEAST, 30_000.0, 0.0),
    )

    assertEquals(1L, SacredSpecies.pick(dens, BestiaKind.BEAST, 0.0, 0.0, worldSeed = 42, settlement = 1))
  }

  @Test
  fun `widens the search when nothing of the kind lives close`() {
    val dens = listOf(SacredSpecies.Den(5, BestiaKind.DRAGON, 12_000.0, 0.0))

    assertEquals(5L, SacredSpecies.pick(dens, BestiaKind.DRAGON, 0.0, 0.0, worldSeed = 42, settlement = 1))
  }

  @Test
  fun `a land without the kind spares nothing`() {
    val dens = listOf(SacredSpecies.Den(5, BestiaKind.DRAGON, 40_000.0, 0.0))

    assertNull(SacredSpecies.pick(dens, BestiaKind.DRAGON, 0.0, 0.0, worldSeed = 42, settlement = 1))
  }

  @Test
  fun `the same town picks the same species every time`() {
    val dens = (1L..6L).map { SacredSpecies.Den(it, BestiaKind.BEAST, it * 100.0, 0.0) }

    val picks = (1..5).map { SacredSpecies.pick(dens, BestiaKind.BEAST, 0.0, 0.0, worldSeed = 7, settlement = 3) }

    assertEquals(1, picks.toSet().size)
  }

  @Test
  fun `different towns can spare different species`() {
    val dens = (1L..6L).map { SacredSpecies.Den(it, BestiaKind.BEAST, it * 100.0, 0.0) }

    val picks = (0..40).mapNotNull { SacredSpecies.pick(dens, BestiaKind.BEAST, 0.0, 0.0, worldSeed = 7, settlement = it) }

    assertTrue(picks.toSet().size > 1)
  }
}
