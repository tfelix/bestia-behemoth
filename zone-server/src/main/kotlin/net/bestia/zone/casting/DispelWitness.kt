package net.bestia.zone.casting

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Hears a Dispel that lifted something, for a target where the lifting is a deed of its own, like a rift's seal. */
fun interface DispelWitness {

  fun lifted(world: World, target: EntityId, caster: EntityId)
}
