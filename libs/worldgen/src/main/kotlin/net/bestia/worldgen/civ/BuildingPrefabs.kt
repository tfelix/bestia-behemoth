package net.bestia.worldgen.civ

/** Every prefab a town is built from. Ids are content ids: the next one goes on the end. */
object BuildingPrefabs {

  val ALL: List<BuildingPrefab> = listOf(
    BuildingPrefab(1, "cottage", setOf(BuildingFunction.RESIDENCE), 6, 10, 1, 2),
    BuildingPrefab(2, "house", setOf(BuildingFunction.RESIDENCE), 8, 12, 2, 2),
    BuildingPrefab(3, "townhouse", setOf(BuildingFunction.RESIDENCE), 10, 14, 2, 4),
    BuildingPrefab(4, "shop", setOf(BuildingFunction.SHOP), 8, 10, 2, 4),
    BuildingPrefab(5, "large_shop", setOf(BuildingFunction.SHOP), 10, 14, 2, 4),
    BuildingPrefab(6, "workshop", setOf(BuildingFunction.CRAFT), 8, 12, 1, 2),
    BuildingPrefab(7, "large_workshop", setOf(BuildingFunction.CRAFT), 10, 16, 1, 4),
    BuildingPrefab(8, "inn", setOf(BuildingFunction.INN), 10, 14, 2, 4),
    BuildingPrefab(9, "large_inn", setOf(BuildingFunction.INN), 14, 18, 2, 6),
    BuildingPrefab(10, "warehouse", setOf(BuildingFunction.WAREHOUSE), 14, 10, 1, 6),
    BuildingPrefab(11, "large_warehouse", setOf(BuildingFunction.WAREHOUSE), 18, 12, 1, 8),
    BuildingPrefab(12, "farmhouse", setOf(BuildingFunction.FARM), 10, 6, 1, 4),
    BuildingPrefab(13, "barn", setOf(BuildingFunction.FARM), 10, 6, 1, 4),
    BuildingPrefab(14, "chapel", setOf(BuildingFunction.TEMPLE), 12, 10, 1, 4),
    BuildingPrefab(15, "temple", setOf(BuildingFunction.TEMPLE), 18, 12, 1, 8),
    BuildingPrefab(16, "guildhouse", setOf(BuildingFunction.CIVIC), 12, 10, 2, 4),
    BuildingPrefab(17, "hall", setOf(BuildingFunction.CIVIC), 16, 12, 1, 6),
    BuildingPrefab(18, "market_hall", setOf(BuildingFunction.MARKET), 16, 12, 1, 6),
    // L and T plans. Each lists the rectangles it stands on; the rest of its box is yard.
    BuildingPrefab(
      19, "l_cottage", setOf(BuildingFunction.RESIDENCE), 10, 10, 1, 2,
      listOf(PrefabWing(0, 0, 6, 10), PrefabWing(6, 4, 4, 6))
    ),
    BuildingPrefab(
      20, "l_house", setOf(BuildingFunction.RESIDENCE), 10, 14, 2, 4,
      listOf(PrefabWing(0, 0, 10, 6), PrefabWing(0, 6, 6, 8))
    ),
    BuildingPrefab(
      21, "t_house", setOf(BuildingFunction.RESIDENCE), 14, 12, 2, 6,
      listOf(PrefabWing(0, 0, 14, 6), PrefabWing(4, 6, 6, 6))
    ),
    BuildingPrefab(
      22, "l_workshop", setOf(BuildingFunction.CRAFT), 12, 14, 1, 2,
      listOf(PrefabWing(0, 0, 6, 14), PrefabWing(6, 8, 6, 6))
    ),
    BuildingPrefab(
      23, "l_inn", setOf(BuildingFunction.INN), 14, 14, 2, 4,
      listOf(PrefabWing(0, 0, 14, 8), PrefabWing(8, 8, 6, 6))
    ),
    // Dwellings under and over the common sizes, so a street is not one house many times.
    BuildingPrefab(24, "hut", setOf(BuildingFunction.RESIDENCE), 6, 6, 1, 2),
    BuildingPrefab(25, "small_house", setOf(BuildingFunction.RESIDENCE), 8, 8, 1, 2),
    BuildingPrefab(26, "longhouse", setOf(BuildingFunction.RESIDENCE), 14, 8, 1, 6),
    BuildingPrefab(27, "large_house", setOf(BuildingFunction.RESIDENCE), 12, 16, 2, 4),
    BuildingPrefab(28, "manor", setOf(BuildingFunction.RESIDENCE), 16, 12, 2, 6),
  )

  private val byId = ALL.associateBy { it.id }

  init {
    require(byId.size == ALL.size) { "a prefab id is used twice" }
    require(ALL.map { it.id } == (1..ALL.size).toList()) { "prefab ids must run 1..${ALL.size} in order" }
  }

  fun of(id: Int): BuildingPrefab {
    return byId[id] ?: throw IllegalArgumentException("no building prefab $id")
  }

  fun forFunction(function: BuildingFunction): List<BuildingPrefab> {
    return ALL.filter { function in it.functions }
  }
}
