package net.bestia.zone.casting.scripts.master

import net.bestia.zone.battle.LineOfSightService
import org.springframework.stereotype.Component

/** Earth Spike (`M_EARTH_SPIKE` in `skills.yml`). */
@Component
class EarthSpike(losService: LineOfSightService) : MasterBolt(losService)
