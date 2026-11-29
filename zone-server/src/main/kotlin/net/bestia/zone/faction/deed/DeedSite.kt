package net.bestia.zone.faction.deed

import net.bestia.zone.geometry.Vec3L

/** Where a deed was done, such as one rift. Deeds of rival Orders at one site open a war zone there. */
data class DeedSite(val key: String, val at: Vec3L)
