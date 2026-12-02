package net.bestia.zone.item.enchant

import net.bestia.bnet.proto.HeldItemEnchantmentProto
import net.bestia.zone.battle.Element
import java.time.Duration
import java.time.Instant

/** An enchantment on a held item as its holder's client sees it: which one, and how long it has left. */
data class HeldItemEnchantment(
  val enchantmentId: Long,
  /** 0 for an enchantment without an end. */
  val remainingSeconds: Float,
  /** What an endow lends the weapon; null for anything else. */
  val element: Element? = null,
  /** An Altar enchantment's points, which name its tier; 0 for anything else. */
  val points: Int = 0,
) {

  fun toProto(): HeldItemEnchantmentProto.HeldItemEnchantment {
    return HeldItemEnchantmentProto.HeldItemEnchantment.newBuilder()
      .setEnchantmentId(enchantmentId.toInt())
      .setRemainingSeconds(remainingSeconds)
      .setElement(element?.name.orEmpty())
      .setPoints(points)
      .build()
  }

  companion object {
    /** An Altar binding as a recipe names it: what it would bind, at which tier, with no end. */
    fun altar(enchantment: ActiveItemEnchantment): HeldItemEnchantment {
      return HeldItemEnchantment(enchantment.enchantment.id, 0f, elementOf(enchantment), pointsOf(enchantment))
    }

    /** Nothing ticks a held item, so an ended enchantment can still be in memory. It is left out here. */
    fun of(enchantments: List<ActiveItemEnchantment>, now: Instant): List<HeldItemEnchantment> {
      return enchantments
        .filterNot { it.hasEnded(now) }
        .map { HeldItemEnchantment(it.enchantment.id, remainingSecondsOf(it, now), elementOf(it), pointsOf(it)) }
    }

    /** An endow and a brand keep their element as an ordinal in [ActiveItemEnchantment.value]; the client names it. */
    private fun elementOf(enchantment: ActiveItemEnchantment): Element? {
      val carriesElement = enchantment.enchantment == ItemEnchantmentId.ENDOWED_WEAPON ||
        enchantment.enchantment == ItemEnchantmentId.ELEMENTAL_BRAND

      return if (carriesElement) Element.entries[enchantment.value] else null
    }

    private fun pointsOf(enchantment: ActiveItemEnchantment): Int {
      return if (enchantment.enchantment in AltarEnchantment.IDS) enchantment.strength else 0
    }

    private fun remainingSecondsOf(enchantment: ActiveItemEnchantment, now: Instant): Float {
      val endsAt = enchantment.endsAt ?: return 0f

      return Duration.between(now, endsAt).toMillis() / 1000f
    }
  }
}
