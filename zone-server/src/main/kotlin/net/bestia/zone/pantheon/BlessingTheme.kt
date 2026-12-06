package net.bestia.zone.pantheon

import net.bestia.zone.battle.status.StatusEffectId

/** The five kinds of blessing a town priest gives; each god's domain falls under one, see [DomainCustoms]. */
enum class BlessingTheme(val effect: StatusEffectId) {
  VALOR(StatusEffectId.VALOR_BLESSING),
  VIGOR(StatusEffectId.VIGOR_BLESSING),
  INSIGHT(StatusEffectId.INSIGHT_BLESSING),
  FORTUNE(StatusEffectId.FORTUNE_BLESSING),
  WARD(StatusEffectId.WARD_BLESSING)
}
