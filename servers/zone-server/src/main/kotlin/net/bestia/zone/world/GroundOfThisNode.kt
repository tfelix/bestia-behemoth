package net.bestia.zone.world

import net.bestia.zone.geometry.Vec3L

/** Which ground this node simulates. A node that is alone simulates all of it. */
fun interface GroundOfThisNode {

  fun has(at: Vec3L): Boolean
}
