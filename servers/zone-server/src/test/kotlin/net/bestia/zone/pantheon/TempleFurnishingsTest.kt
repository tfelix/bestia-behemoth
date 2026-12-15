package net.bestia.zone.pantheon

import io.mockk.mockk
import net.bestia.worldgen.core.Domain
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.structure.prefab.BuildingPrefabCatalogue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.math.PI

class TempleFurnishingsTest {

  private val prefabs = BuildingPrefabCatalogue(StructurePieceCatalogue().apply { load() }).apply { load() }
  private val furnishings = TempleFurnishings(mockk(), prefabs, mockk(), PropKindRegistry().also { it.load() }, mockk(), mockk())
  private val patron = TownPatron(settlement = 3, deity = 0, domain = Domain.SEA, sacredSpecies = null)
  private val origin = Vec3L(100, 200, 30)

  @Test
  fun `a temple holds its altar, idol, braziers, offering bowl, pews and banners, but not the priest's counter`() {
    val sites = furnishings.interiorOf(prefabs.of(TEMPLE), origin, 0, patron)

    val counts = sites.groupingBy { it.kind }.eachCount()
    assertEquals(
      mapOf(
        StaticEntityKind.TEMPLE_ALTAR to 1, StaticEntityKind.TEMPLE_IDOL to 1, StaticEntityKind.TEMPLE_BRAZIER to 2,
        StaticEntityKind.OFFERING_BOWL to 1, StaticEntityKind.TEMPLE_PEW to 4, StaticEntityKind.TEMPLE_BANNER to 2,
      ),
      counts,
    )
  }

  @Test
  fun `a god the town took in stands beside its own god's idol`() {
    val second = TownPatron(settlement = 3, deity = 5, domain = Domain.SKY, sacredSpecies = null)

    val idols = furnishings.interiorOf(prefabs.of(TEMPLE), origin, 0, patron, second).filter { it.kind == StaticEntityKind.TEMPLE_IDOL }

    assertEquals(setOf(Domain.SEA.ordinal, Domain.SKY.ordinal), idols.map { it.variant }.toSet())
    assertEquals(idols[0].position.y, idols[1].position.y, "side by side, both facing the door")
  }

  @Test
  fun `the altar wears the god's domain and faces the door`() {
    val altar = furnishings.interiorOf(prefabs.of(TEMPLE), origin, 0, patron).single { it.kind == StaticEntityKind.TEMPLE_ALTAR }

    assertEquals(Vec3L(108, 208, 30), altar.position)
    assertEquals(Domain.SEA.ordinal, altar.variant)
    assertEquals((PI / 2).toFloat(), altar.yaw, 1e-6f)
    assertEquals(10, altar.heightDm)
  }

  @Test
  fun `a turned temple turns its furnishings with it`() {
    val sites = furnishings.interiorOf(prefabs.of(TEMPLE), origin, 1, patron)
    val altar = sites.single { it.kind == StaticEntityKind.TEMPLE_ALTAR }
    val brazier = sites.first { it.kind == StaticEntityKind.TEMPLE_BRAZIER }

    assertEquals(Vec3L(108, 192, 30), altar.position)
    assertEquals(PI.toFloat(), altar.yaw, 1e-6f)
    assertEquals(0, brazier.variant)
  }

  private companion object {
    const val TEMPLE = 15
  }
}
