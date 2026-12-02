package net.bestia.zone.battle.status.scripts

import org.springframework.stereotype.Component

/** `status_effects.yml` id 328 (`OVERHEATING`): the air is hotter than the body's comfort window. */
@Component
class Overheating : WeatherDiscomfort()
