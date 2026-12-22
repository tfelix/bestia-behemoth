package net.bestia.worldgen.history

import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.pipeline.TestWorlds
import net.bestia.worldgen.vector.AreaFeature
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.vector.PointMarker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What history raises at a town must leave the town's own houses standing beside it, not on it. */
class SitesBesideTownsTest {

  private val sites by lazy {
    features.filterIsInstance<PointMarker>()
      .filter { it.kind == FeatureKind.MONUMENT || it.kind == FeatureKind.SANCTUARY || it.kind == FeatureKind.TOMB }
  }

  private val features by lazy {
    // The world the servers run, which has both monuments and the tombs of town and city rulers.
    TestWorlds.get(WorldConfig(seed = 11_753_242L, widthCells = 128, heightCells = 128)).world.features.all()
  }

  @Test
  fun `no house stands on a monument, a sanctuary or a tomb`() {
    val houses = features.filterIsInstance<FootprintFeature>().filter { it.kind == FeatureKind.BUILDING }
    assertTrue(sites.any { it.kind == FeatureKind.MONUMENT }, "no monument in this world")
    assertTrue(sites.any { it.kind == FeatureKind.TOMB }, "no tomb in this world")

    val builtOver = sites.filter { site ->
      houses.any { it.center.distanceTo(site.position) < site.attribute(SiteChannels.RADIUS) }
    }

    assertEquals(emptyList(), builtOver.map { "${it.kind} at ${it.position}" })
  }

  @Test
  fun `nobody ploughs over a tomb`() {
    val fields = features.filterIsInstance<AreaFeature>().filter { it.kind == FeatureKind.FIELD }
    assertTrue(fields.isNotEmpty(), "no field in this world")

    val ploughed = sites.filter { site ->
      fields.any { it.contains(site.position.x, site.position.y) || it.ring.project(site.position).distance < site.attribute(SiteChannels.RADIUS) }
    }

    assertEquals(emptyList(), ploughed.map { "${it.kind} at ${it.position}" })
  }
}
