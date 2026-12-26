package net.bestia.zone.prop

import net.bestia.worldgen.voxel.HerbKind
import net.bestia.worldgen.poi.PoiKind
import net.bestia.worldgen.voxel.PropKind
import net.bestia.zone.ground.fire.GroundFireConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.bed.BedScript

/**
 * `prop-kinds.yml` describes every kind that can reach a client.
 *
 * `PropKindRegistry.load` already refuses to start without one row per [StaticEntityKind], so this adds no rule -
 * it moves *when* the refusal happens. Without it the first sign of a kind added to the enum and forgotten in the
 * YAML is a server that will not boot, found by whoever next starts one; with it, it is a red test in the commit
 * that added the constant.
 *
 * `WorldObjectResidencyTest` cannot cover this: it stubs the registry deliberately, because what it is testing is
 * refcounting rather than configuration.
 */
class PropKindRegistryTest {

  @Test
  fun `every static entity kind is described`() {
    // The require inside load() is the assertion; this fails with its message rather than duplicating it.
    val registry = PropKindRegistry()
    registry.load()

    for (kind in StaticEntityKind.entries) {
      assertTrue(registry.of(kind).maxHp > 0, "$kind has no usable health")
      assertTrue(registry.of(kind).variants >= 1, "$kind has no mesh")
    }
  }

  /** The script is found by its class name, so a renamed class leaves a bed nobody can lie down in. */
  @Test
  fun `the script a kind names exists`() {
    val registry = PropKindRegistry().also { it.load() }

    assertEquals(mapOf(StaticEntityKind.BED to BedScript::class.simpleName), scriptsOf(registry))
  }

  private fun scriptsOf(registry: PropKindRegistry): Map<StaticEntityKind, String?> {
    return StaticEntityKind.entries.associateWith { registry.of(it).script }.filterValues { it != null }
  }

  /**
   * The presence of a `collect` block is the only rule for what a click may take, so this pins the kinds it is
   * true for. One appearing here without a matching `Collectible = true` row in the client's `PropAppearance`
   * is a drift the server answers with `COLLECT_NOT_COLLECTIBLE` rather than an item.
   */
  @Test
  fun `exactly the minerals, the plants, the ground loot and the battle remains are collectible, and each names an item`() {
    val registry = PropKindRegistry().also { it.load() }

    val collectible = StaticEntityKind.entries.filter { registry.of(it).collect != null }

    assertEquals(MINERALS + PLANTS + RARE_HERBS + GROUND_LOOT + BATTLE_REMAINS, collectible.toSet())

    for (kind in collectible) {
      val collect = registry.of(kind).collect!!
      assertTrue(collect.itemId > 0, "$kind yields no item")
      assertTrue(collect.amount > 0, "$kind yields nothing")
    }
  }

  /**
   * A picked mineral is gone and a picked plant comes back.
   *
   * The distinction the two halves of `collect` have to keep, and it is the reason this is not one assertion
   * over every collectible kind. A mined-out crystal is terminal - `shouldEmit` drops it for good - while a
   * herb regrows, which is the first thing in the world that is both picked *and* temporary. Getting it the
   * wrong way round is invisible: an infinitely re-collectible crystal and a herb that never returns both look
   * entirely healthy in the moment they are collected.
   */
  @Test
  fun `minerals and battle remains do not come back and plants do`() {
    val registry = PropKindRegistry().also { it.load() }

    for (kind in MINERALS + BATTLE_REMAINS) {
      assertEquals(null, registry.of(kind).regrowSeconds, "$kind would come back after being picked")
    }

    for (kind in PLANTS + GROUND_LOOT) {
      val regrow = registry.of(kind).regrowSeconds
      assertTrue(regrow != null && regrow > 0, "$kind is picked once and never comes back")
    }
  }

  /** Only a tree leaves a stump and grows back in stages, a week each, from a grown tree within 12 m. */
  @Test
  fun `trees grow back in week-long stages and nothing else does`() {
    val registry = PropKindRegistry().also { it.load() }

    val regrowing = StaticEntityKind.entries.filter { registry.of(it).regrowth != null }
    assertEquals(setOf(StaticEntityKind.TREE, StaticEntityKind.BLIGHTED_TREE), regrowing.toSet())

    for (kind in regrowing) {
      val regrowth = registry.of(kind).regrowth!!
      assertEquals(7 * 24 * 3600L, regrowth.stageSeconds, "$kind")
      assertEquals(12L, regrowth.neighbourRadius, "$kind")
      assertEquals(null, registry.of(kind).regrowSeconds, "$kind would also regrow the old way")
    }
  }

  /**
   * A boulder is broken for stone, not picked up, and a broken one comes back.
   *
   * The one generated kind whose `loot` is set, so this is also what keeps that field from going back to empty
   * by accident: a boulder that dropped nothing would be three hundred hit points of scenery.
   */
  @Test
  fun `a boulder is broken for stone and comes back`() {
    val boulder = PropKindRegistry().also { it.load() }.of(StaticEntityKind.BOULDER)

    assertEquals(null, boulder.collect, "a boulder is not picked up")
    assertTrue(boulder.loot.any { it.itemId == QUARRIED_STONE && it.dropChance == 10_000 }, "no certain stone")
    assertTrue((boulder.regrowSeconds ?: 0) > 0, "a broken boulder never comes back")
  }

  /**
   * A grass fire kills a plant it passes over.
   *
   * `GroundFireConfig.damagePerTick` is what this is measured against - a plant tougher than a few ticks of
   * fire would leave a burnt meadow with every herb in it standing, which is the artefact the whole burnable
   * ground work exists to avoid. Deliberately loose: what matters is the order of magnitude, not the number.
   */
  @Test
  fun `a plant dies to a few ticks of fire`() {
    val registry = PropKindRegistry().also { it.load() }

    val perTick = GroundFireConfig().damagePerTick
    val survivable = FIRE_TICKS_TO_KILL_A_PLANT * perTick

    for (kind in PLANTS) {
      val maxHp = registry.of(kind).maxHp
      assertTrue(maxHp <= survivable, "$kind has $maxHp hp against $perTick damage a tick, so it outlasts a fire")
    }
  }

  /** Two POIs on one runtime kind would draw both with one scene and configure both with one row. */
  @Test
  fun `each POI has its own runtime kind`() {
    val mapped = PoiKind.entries.map { StaticEntityKind.ofPoi(it) }

    assertEquals(PoiKind.entries.size, mapped.toSet().size, "two POIs share a runtime kind: $mapped")
    for ((poi, kind) in PoiKind.entries.zip(mapped)) {
      assertEquals("POI_${poi.name}", kind.name, "${poi.label} is mapped to the wrong runtime kind")
    }
  }

  @Test
  fun `exactly the POI kinds carry a POI block`() {
    val registry = PropKindRegistry().also { it.load() }

    val pois = StaticEntityKind.entries.filter { registry.of(it).poi != null }

    assertEquals(PoiKind.entries.map { StaticEntityKind.ofPoi(it) }.toSet(), pois.toSet())
  }

  /**
   * Each ground cover kind reaches its own runtime kind, blighted and not.
   *
   * `StaticEntityKind.of` is an exhaustive `when` over `PropKind`, so a *missing* arm is a compile error and
   * needs no test. What a compiler cannot see is an arm pointing at the wrong constant - three near-identical
   * pairs written in a row is exactly where a copy-paste puts a reed's mesh on a herb.
   */
  @Test
  fun `each ground cover kind has its own runtime kind, blighted and not`() {
    val mapped = GROUND_COVER.flatMap { kind ->
      listOf(false, true).map { blighted -> StaticEntityKind.of(kind, blighted, large = false) }
    }

    assertEquals(GROUND_COVER.size * 2, mapped.toSet().size, "two ground cover kinds share a runtime kind: $mapped")
    assertEquals(PLANTS, mapped.toSet())

    for (kind in GROUND_COVER) {
      assertEquals(kind.name, StaticEntityKind.of(kind, blighted = false, large = false).name)
      assertEquals("BLIGHTED_${kind.name}", StaticEntityKind.of(kind, blighted = true, large = false).name)
    }
  }

  @Test
  fun `each herb kind has its own runtime kind`() {
    val herbs = HerbKind.entries.map { StaticEntityKind.of(PropKind.HERB, blighted = false, large = false, it.ordinal) }

    assertEquals(HerbKind.entries.size, herbs.toSet().size, "two herb kinds share a runtime kind: $herbs")
    assertEquals(RARE_HERBS + StaticEntityKind.HERB, herbs.toSet())
  }

  private companion object {

    /** worldgen's ground cover kinds. Named here rather than imported so a rename of either side shows up. */
    val GROUND_COVER = listOf(PropKind.HERB, PropKind.SHRUB, PropKind.REED)

    /** Picked once and gone: `shouldEmit` drops a depleted one for good. */
    val MINERALS = setOf(
      StaticEntityKind.MANA_CRYSTAL_SMALL,
      StaticEntityKind.MANA_CRYSTAL_LARGE,
      StaticEntityKind.AETHERITE_SHARD_SMALL,
      StaticEntityKind.AETHERITE_SHARD_LARGE
    )

    /** Picked and grown back. worldgen's ground cover, each kind with its blighted twin. */
    val PLANTS = setOf(
      StaticEntityKind.HERB,
      StaticEntityKind.BLIGHTED_HERB,
      StaticEntityKind.SHRUB,
      StaticEntityKind.BLIGHTED_SHRUB,
      StaticEntityKind.REED,
      StaticEntityKind.BLIGHTED_REED
    )

    /** The herbs a `HerbKind` other than WILD becomes, the forage patch among them. */
    val RARE_HERBS = setOf(
      StaticEntityKind.MEDICINAL_HERB,
      StaticEntityKind.MANA_HERB,
      StaticEntityKind.FROST_HERB,
      StaticEntityKind.SUN_HERB,
      StaticEntityKind.GHOST_HERB,
      StaticEntityKind.FORAGE_PATCH,
    )

    /** Picked up as it lies, and back after a while: worldgen's loose stones, sticks, resin, sand and amethyst. */
    val GROUND_LOOT = setOf(
      StaticEntityKind.LOOSE_STONE,
      StaticEntityKind.STICK,
      StaticEntityKind.RESIN,
      StaticEntityKind.SAND_PILE,
      StaticEntityKind.AMETHYST_CLUSTER
    )

    /** Picked off a battlefield and gone, like a mineral. */
    val BATTLE_REMAINS = setOf(
      StaticEntityKind.FIXTURE_BONES,
      StaticEntityKind.FIXTURE_RUSTED_BLADE,
      StaticEntityKind.FIXTURE_BROKEN_SHIELD
    )

    /** `quarried_stone` in `items.yml`. */
    const val QUARRIED_STONE = 62L

    /** How many ticks of fire a plant may survive before a burnt meadow looks untouched. */
    const val FIRE_TICKS_TO_KILL_A_PLANT = 3
  }
}
