package net.bestia.zone.casting.scripts.master

import net.bestia.zone.battle.LineOfSightService
import org.springframework.stereotype.Component

/** Fire Bolt (`M_FIREBOLT` in `skills.yml`). */
@Component
class Firebolt(losService: LineOfSightService) : MasterBolt(losService)
