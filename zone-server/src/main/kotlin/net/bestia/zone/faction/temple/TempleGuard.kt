package net.bestia.zone.faction.temple

import net.bestia.zone.ecs.core.Component

/** A guard hired for the temple named by the structure row of its site. */
data class TempleGuard(val siteStructureId: Long) : Component
