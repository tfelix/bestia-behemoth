package net.bestia.zone.cluster.handoff

import net.bestia.zone.ecs.codec.EntityImage

/** @property viewers the accounts that see the entity now and were not told it left */
class Traveller(val image: EntityImage, val viewers: LongArray)
