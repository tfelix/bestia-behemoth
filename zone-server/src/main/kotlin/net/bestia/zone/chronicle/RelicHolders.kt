package net.bestia.zone.chronicle

/** Who carries a relic now. The treasure slice knows the copies; the chronicle only keeps what happened. */
fun interface RelicHolders {

  /** The master with the copy of [artifact] in their bag or a bestia's bag, or null when no master carries it. */
  fun holderOf(artifact: Int): LivingChronicle.Doer?
}
