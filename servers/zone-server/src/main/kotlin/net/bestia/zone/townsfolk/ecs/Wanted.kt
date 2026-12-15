package net.bestia.zone.townsfolk.ecs

import net.bestia.zone.ecs.core.Component

/**
 * On a master townsfolk of [settlement] saw stealing from their temple. Each guard among [seenBy] goes after the
 * thief while the thief is still in the town, until [untilMs].
 *
 * @property seenBy the townsfolk identities who saw it
 */
data class Wanted(val settlement: Int, val untilMs: Long, val seenBy: Set<Long>) : Component
