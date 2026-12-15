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
