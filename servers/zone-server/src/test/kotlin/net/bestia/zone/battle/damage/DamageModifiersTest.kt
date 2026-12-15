package net.bestia.zone.battle.damage

import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.battle.Element
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DamageModifiersTest {

  private val sword = HitKind.physical(HitReach.MELEE)

  @Test
  fun `reductions in one category add up`() {
    val defender = side(DamageModifiers(takenFromKind = mapOf(BestiaKind.HUMANOID to 60)))

    assertEquals(40, DamageModifiers.weigh(100, sword, side(kind = BestiaKind.HUMANOID), defender))
  }

  /** The warrior tree's worked example: Iron Skin 15 % and Shield Wall 35 % add, Magic Armor 30 % multiplies. */
  @Test
  fun `the docs' stack of Iron Skin, Shield Wall and Magic Armor takes a sword to 35 percent`() {
    val defender = side(DamageModifiers(takenByForm = mapOf(HitForm.PHYSICAL to 15 + 35), takenFromAnyHit = 30))

    assertEquals(35, DamageModifiers.weigh(100, sword, side(), defender))
  }

  @Test
  fun `categories multiply`() {
    val defender = side(
      DamageModifiers(
        takenFromKind = mapOf(BestiaKind.HUMANOID to 30),
        takenByReach = mapOf(HitReach.MELEE to 20),
      )
    )

    assertEquals(56, DamageModifiers.weigh(100, sword, side(kind = BestiaKind.HUMANOID), defender))
  }

  @Test
  fun `the attacker's bonus against the defender's kind raises the hit`() {
    val attacker = side(DamageModifiers(dealtVsKind = mapOf(BestiaKind.DEMON to 25)))

    assertEquals(125, DamageModifiers.weigh(100, sword, attacker, side(kind = BestiaKind.DEMON)))
    assertEquals(100, DamageModifiers.weigh(100, sword, attacker, side(kind = BestiaKind.BEAST)))
  }

  @Test
  fun `a bonus against one target is a category of its own`() {
    val attacker = side(DamageModifiers(dealtVsKind = mapOf(BestiaKind.DEMON to 20)))

    assertEquals(180, DamageModifiers.weigh(100, sword, attacker, side(kind = BestiaKind.DEMON), dealtVsTargetPercent = 50))
  }

  @Test
  fun `a physical reduction leaves a spell alone`() {
    val defender = side(DamageModifiers(takenByForm = mapOf(HitForm.PHYSICAL to 15)))

    assertEquals(85, DamageModifiers.weigh(100, sword, null, defender))
    assertEquals(100, DamageModifiers.weigh(100, HitKind.magic(Element.FIRE), null, defender))
  }

  @Test
  fun `a full reduction stops the hit and an untyped hit is never weighed`() {
    val defender = side(DamageModifiers(takenByForm = mapOf(HitForm.MAGIC to 120)))

    assertEquals(0, DamageModifiers.weigh(100, HitKind.magic(), null, defender))
    assertEquals(100, DamageModifiers.weigh(100, HitKind.UNTYPED, null, defender))
  }

  @Test
  fun `the unholy count once, whether Undead by kind, by element or both`() {
    val bane = side(DamageModifiers(dealtVsUnholy = 25, takenFromUnholy = 30))

    assertEquals(125, DamageModifiers.weigh(100, sword, bane, side(kind = BestiaKind.UNDEAD, element = Element.UNDEAD_2)))
    assertEquals(125, DamageModifiers.weigh(100, sword, bane, side(kind = BestiaKind.DRAGON, element = Element.UNDEAD_4)))
    assertEquals(125, DamageModifiers.weigh(100, sword, bane, side(kind = BestiaKind.DEMON)))
    assertEquals(100, DamageModifiers.weigh(100, sword, bane, side(kind = BestiaKind.BEAST)))
    assertEquals(70, DamageModifiers.weigh(100, sword, side(kind = BestiaKind.DEMON), bane))
  }

  @Test
  fun `a bonus against anything raises every hit and multiplies with the others`() {
    val attacker = side(DamageModifiers(dealtVsAny = 3, dealtVsKind = mapOf(BestiaKind.DEMON to 20)))

    assertEquals(103, DamageModifiers.weigh(100, sword, attacker, side(kind = BestiaKind.BEAST)))
    assertEquals(123, DamageModifiers.weigh(100, sword, attacker, side(kind = BestiaKind.DEMON)))
  }

  private fun side(
    modifiers: DamageModifiers = DamageModifiers.NONE,
    kind: BestiaKind? = null,
    element: Element = Element.NORMAL,
  ) = DamageModifiers.Side(modifiers, kind, element, boss = false)
}
