package net.bestia.zone.casting.scripts.bestia

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.status.StatusEffectId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BestiaAreaVisualTest {

  @Test
  fun `every element's patch has a visual of its own, and the rest burn like Ember`() {
    val patches = Element.entries.filter { it == it.base }.associateWith { BestiaAreaVisual.patchOf(it) }

    assertEquals(
      mapOf(
        Element.NORMAL to 1L, Element.WATER to 21L, Element.EARTH to 22L, Element.FIRE to 1L, Element.WIND to 23L,
        Element.POISON to 24L, Element.HOLY to 25L, Element.SHADOW to 26L, Element.GHOST to 27L, Element.UNDEAD to 28L,
      ),
      patches
    )
    assertEquals(21L, BestiaAreaVisual.patchOf(Element.WATER_3), "a level of an element looks like the element")
  }

  @Test
  fun `the storms and zones have their own, and fall back to their element's patch`() {
    assertEquals(29L, BestiaAreaVisual.stormOf(Element.WIND))
    assertEquals(30L, BestiaAreaVisual.stormOf(Element.SHADOW))
    assertEquals(24L, BestiaAreaVisual.stormOf(Element.POISON))

    assertEquals(11L, BestiaAreaVisual.zoneOf(StatusEffectId.QUAGMIRED, Element.EARTH))
    assertEquals(31L, BestiaAreaVisual.zoneOf(StatusEffectId.SHELTERED, Element.WIND))
    assertEquals(23L, BestiaAreaVisual.zoneOf(null, Element.WIND))
  }
}
