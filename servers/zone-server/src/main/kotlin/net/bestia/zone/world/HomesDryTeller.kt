package net.bestia.zone.world

/** Tells the other nodes whether the homes on this node's ground are dry. */
fun interface HomesDryTeller {

  fun tell(homes: SpawnPointAvailability.HomesDry)
}
