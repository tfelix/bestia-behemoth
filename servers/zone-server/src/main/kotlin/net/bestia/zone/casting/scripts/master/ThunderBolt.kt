package net.bestia.zone.casting.scripts.master

import net.bestia.zone.battle.LineOfSightService
import org.springframework.stereotype.Component

/** Thunder Bolt (`M_THUNDER_BOLT` in `skills.yml`). */
@Component
class ThunderBolt(losService: LineOfSightService) : MasterBolt(losService)
