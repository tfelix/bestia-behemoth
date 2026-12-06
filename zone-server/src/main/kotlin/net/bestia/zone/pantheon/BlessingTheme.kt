package net.bestia.zone.pantheon

import net.bestia.zone.battle.status.StatusEffectId

/**
 * The five kinds of blessing a town priest gives; each god's domain falls under one, see [DomainCustoms].
 *
 * @param charm the `items.yml` identifier of the charm its priests sell at the god's feast
 * @param laurel the `items.yml` identifier of the soulbound laurel the feast contest's winners are sent
 */
enum class BlessingTheme(val effect: StatusEffectId, val charm: String, val laurel: String) {
  VALOR(StatusEffectId.VALOR_BLESSING, "valor_charm", "valor_laurel"),
  VIGOR(StatusEffectId.VIGOR_BLESSING, "vigor_charm", "vigor_laurel"),
  INSIGHT(StatusEffectId.INSIGHT_BLESSING, "insight_charm", "insight_laurel"),
  FORTUNE(StatusEffectId.FORTUNE_BLESSING, "fortune_charm", "fortune_laurel"),
  WARD(StatusEffectId.WARD_BLESSING, "ward_charm", "ward_laurel"),
}
