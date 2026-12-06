package net.bestia.zone.casting.scripts.master

import net.bestia.zone.battle.LineOfSightService
import org.springframework.stereotype.Component

/** Ice Bolt (`M_ICE_BOLT` in `skills.yml`). */
@Component
class IceBolt(losService: LineOfSightService) : MasterBolt(losService)
