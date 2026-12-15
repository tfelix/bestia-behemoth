package net.bestia.zone.battle.damage

import net.bestia.zone.battle.Element
import kotlin.test.Test
import kotlin.test.assertEquals

class ElementalSpellWetTest {

  @Test
  fun `a wet target takes less from fire and earth spells and more from water and wind`() {
    assertEquals(75, spell(Element.FIRE, wet = true))
    assertEquals(75, spell(Element.EARTH, wet = true))
    assertEquals(125, spell(Element.WATER, wet = true))
    assertEquals(125, spell(Element.WIND, wet = true))
    assertEquals(100, spell(Element.HOLY, wet = true))
  }

  @Test
  fun `a dry target takes the element table alone`() {
    assertEquals(100, spell(Element.FIRE, wet = false))
  }

  private fun spell(element: Element, wet: Boolean): Int {
    return ElementalSpell.damage(
      100f, element, Element.NORMAL, emptyMap(), targetMagicDefense = 0, targetWet = wet
    )
  }
}
