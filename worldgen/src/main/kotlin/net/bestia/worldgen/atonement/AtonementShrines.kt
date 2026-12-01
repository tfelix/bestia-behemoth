package net.bestia.worldgen.atonement

import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker

/** The world's Shrines of Atonement, so the server need not know the marker channels. */
object AtonementShrines {

  fun of(generated: GeneratedWorld): List<AtonementShrine> {
    return generated.world.features.all()
      .filter { it.kind == FeatureKind.ATONEMENT_SHRINE }
      .filterIsInstance<PointMarker>()
      .map { AtonementShrine(it.attribute(AtonementShrineChannels.INDEX).toInt(), it.position.x, it.position.y) }
      .sortedBy { it.index }
  }
}
