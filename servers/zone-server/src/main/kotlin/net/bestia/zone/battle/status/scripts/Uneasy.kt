package net.bestia.zone.battle.status.scripts

import org.springframework.stereotype.Component

/** `status_effects.yml` id 330 (`UNEASY`): weather the species dislikes. */
@Component
class Uneasy : WeatherMood(staminaRegenPercent = -50)
