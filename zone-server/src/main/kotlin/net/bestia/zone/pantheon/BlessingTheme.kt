package net.bestia.zone.pantheon

import net.bestia.zone.battle.status.StatusEffectId

/**
 * The five kinds of blessing a town priest gives; each god's domain falls under one, see [DomainCustoms].
 *
 * @param charm the `items.yml` identifier of the charm its priests sell at the god's feast
 */
enum class BlessingTheme(val effect: StatusEffectId, val charm: String) {
  VALOR(StatusEffectId.VALOR_BLESSING, "valor_charm"),
  VIGOR(StatusEffectId.VIGOR_BLESSING, "vigor_charm"),
  INSIGHT(StatusEffectId.INSIGHT_BLESSING, "insight_charm"),
  FORTUNE(StatusEffectId.FORTUNE_BLESSING, "fortune_charm"),
  WARD(StatusEffectId.WARD_BLESSING, "ward_charm"),
}
