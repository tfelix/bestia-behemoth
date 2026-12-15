package net.bestia.zone.battle.status.scripts

import org.springframework.stereotype.Component

/** `status_effects.yml` id 329 (`IN_ITS_ELEMENT`): weather the species likes, inside its comfort window. */
@Component
class InItsElement : WeatherMood(staminaRegenPercent = 50)
