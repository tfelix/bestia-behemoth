package net.bestia.zone.architecture

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * In a cluster every node runs every boot runner. One that loads or raises things at places in the world must do
 * it for the cells the node owns; a new boot runner has to say which kind it is.
 */
class BootLoadRulesTest {

  /** Runners that do the same on every node, each with why that is right. */
  private val sameOnEveryNode = mapOf(
    "boot/AmbientSpawnerBootRunner.kt" to "it checks this node's configuration",
    "boot/BlueprintPointsBootRunner.kt" to "it derives a table from the recipes",
    "boot/CardBootRunner.kt" to "a card's origin goes with the card, to whichever node holds it",
    "boot/CatalogueWarmUpBootRunner.kt" to "it fills this node's content caches",
    "boot/CellClaimBootRunner.kt" to "it settles which cells are this node's",
    "boot/ContentValidationBootRunner.kt" to "it checks the content this node imported",
    "boot/DialogImporterBootRunner.kt" to "content import",
    "boot/EquipmentScriptBinderBootRunner.kt" to "it binds scripts to this node's item catalogue",
    "boot/GuildSkillTreeImporterBootRunner.kt" to "content import",
    "boot/ItemEnchantmentImporterBootRunner.kt" to "content import",
    "boot/ItemImporterBootRunner.kt" to "content import",
    "boot/MasterSkillTreeImporterBootRunner.kt" to "content import",
    "boot/MobImporterBootRunner.kt" to "content import",
    "boot/MoveGroupBootRunner.kt" to "it groups the cells from ground every node knows, under the boot lock",
    "boot/PassiveSkillScriptBinderBootRunner.kt" to "it binds scripts to this node's skill catalogue",
    "boot/PlaceIndexBootRunner.kt" to "it indexes the generated world, which every node holds whole",
    "boot/ProvinceBorderBootRunner.kt" to "it traces the generated world, which every node holds whole",
    "boot/RecipeImporterBootRunner.kt" to "content import",
    "boot/SkillIdsBootRunner.kt" to "it reads the skill ids into this node's memory",
    "boot/SkillImporterBootRunner.kt" to "content import",
    "boot/SocketServerBootRunner.kt" to "it opens this node's socket",
    "boot/StarterKitImporterBootRunner.kt" to "content import",
    "boot/StatusEffectImporterBootRunner.kt" to "content import",
    "boot/TradeReservationCleanupBootRunner.kt" to "it frees the trades this node began",
    "boot/WorldBootRunner.kt" to "it starts this node's tick",
    "boot/WorldGenerationBootRunner.kt" to "every node rebuilds the generated world",
    "boot/YmlImporterBootRunner.kt" to "the base class of the content imports",
    "boot/ZoneReadyBootRunner.kt" to "it marks this node ready",
  )

  /**
   * Runners that only touch what an earlier runner loaded for the node's cells: structures, mobs, ward stones.
   */
  private val followsWhatIsLoaded = setOf(
    "boot/BreedingBootRunner.kt",
    "boot/ConstructionSiteBootRunner.kt",
    "boot/DenPackRestoreBootRunner.kt",
    "boot/HarvesterBootRunner.kt",
    "boot/MapPoiBootRunner.kt",
    "boot/StatusEffectRestoreBootRunner.kt",
    "boot/WardStoneBootRunner.kt",
  )

  /**
   * Registries every node reads whole. A change on one node does not reach the others until they send change
   * events. May only shrink.
   */
  private val registryCopiedToEveryNode = setOf(
    "boot/ContributionBootRunner.kt",
    "boot/HeirloomBootRunner.kt",
    "boot/HonorBootRunner.kt",
    "boot/NamedPlacesBootRunner.kt",
    "boot/PlayerAuctionHouseBootRunner.kt",
    "boot/RouteKnowledgeBootRunner.kt",
    "boot/RumourBootRunner.kt",
    "boot/SettlementEconomyBootRunner.kt",
    "boot/SettlementFateBootRunner.kt",
    "boot/SettlementSpawnPointBootRunner.kt",
    "boot/TreasureBootRunner.kt",
    "text/WorldTextBootRunner.kt",
  )

  /**
   * One-time repairs and jobs that write at boot. Two nodes booting together would both do them; they belong
   * under a lease. May only shrink.
   */
  private val writesAtBoot = setOf(
    "boot/GuildTaxCapBootRunner.kt",
    "boot/PlayerBestiaEntityIdBootRunner.kt",
    "boot/PlayerBestiaGeneticsBootRunner.kt",
    "prose/TextJobBootRunner.kt",
    "questgen/QuestPlanningBootRunner.kt",
  )

  /**
   * State at a place that is still loaded for the whole world, each for its own reason: mana and corruption
   * tiles span four cells, rifts are run by one director for all nodes, and a gateway streams prop divergence
   * for chunks it does not simulate. May only shrink.
   */
  private val wholeWorldForNow = setOf(
    "boot/CorruptionBootRunner.kt",
    "boot/ManaBootRunner.kt",
    "boot/RiftBootRunner.kt",
    "boot/WorldObjectDivergenceBootRunner.kt",
  )

  /** Runners whose service raises or loads only what lies in the node's cells; the service asks `OwnedCells`. */
  private val byCellInItsService = mapOf(
    "boot/AtonementShrineBootRunner.kt" to "atonement/ShrinesOfAtonement.kt",
    "boot/BattlefieldHauntBootRunner.kt" to "spawn/ecs/BattlefieldHaunts.kt",
    "boot/EnvoyBootRunner.kt" to "faction/envoy/Envoys.kt",
    "boot/OmenScarBootRunner.kt" to "prop/omen/OmenScars.kt",
    "boot/PoiBootRunner.kt" to "poi/PoiService.kt",
    "boot/RelicGuardBootRunner.kt" to "treasure/RelicGuards.kt",
    "boot/StrongholdBootRunner.kt" to "stronghold/SeedSpots.kt",
    "boot/TempleBootRunner.kt" to "faction/temple/TempleSites.kt",
    "boot/ScorchBootRunner.kt" to "ground/fire/ScorchRegistry.kt",
    "boot/TownSignBootRunner.kt" to "townworks/sign/TownSigns.kt",
    "boot/WaterBootRunner.kt" to "water/WaterJournal.kt",
    "boot/WorldBossLairBootRunner.kt" to "worldboss/WorldBossLairService.kt",
  )

  @Test
  fun `a boot runner loads its node's cells or is known not to`() {
    val notByCell = bootRunners()
      .filterNot { (file, text) -> "ownedCells." in text || file in byCellInItsService }
      .map { (file, _) -> file }

    val knownNotTo = sameOnEveryNode.keys + followsWhatIsLoaded + registryCopiedToEveryNode + writesAtBoot + wholeWorldForNow

    assertEquals(knownNotTo.sorted(), notByCell.sorted())
  }

  @Test
  fun `a service that is said to work by cell asks which cells the node owns`() {
    val root = Path.of("src/main/kotlin/net/bestia/zone")
    val notAsking = byCellInItsService.values.filterNot { "ownedCells.owns" in root.resolve(it).readText() }

    assertEquals(emptyList(), notAsking)
  }

  /**
   * What loads a by-cell runner's state when a cell comes in while the world runs. Without one, a cell that
   * moves to this node would arrive without that state.
   */
  private val loadsItsCellsAtRuntime = mapOf(
    "blackboard/BlackboardBootRunner.kt" to "blackboard/StartTownBoardLoader.kt",
    "boot/AtonementShrineBootRunner.kt" to "atonement/ShrinesOfAtonement.kt",
    "boot/BattlefieldHauntBootRunner.kt" to "spawn/ecs/BattlefieldHaunts.kt",
    "boot/CardDealerBootRunner.kt" to "cards/dealer/CardDealers.kt",
    "boot/ChunkEditBootRunner.kt" to "boot/TerrainEditCellLoad.kt",
    "boot/EnvoyBootRunner.kt" to "faction/envoy/Envoys.kt",
    "boot/OmenScarBootRunner.kt" to "prop/omen/OmenScars.kt",
    "boot/PlayerStructureBootRunner.kt" to "boot/StructureCellLoad.kt",
    "boot/PoiBootRunner.kt" to "poi/PoiService.kt",
    "boot/RelicGuardBootRunner.kt" to "treasure/RelicGuards.kt",
    "boot/ScorchBootRunner.kt" to "ground/fire/ScorchRegistry.kt",
    "boot/SpellBindingBootRunner.kt" to "spellbinding/GroundBindingCells.kt",
    "boot/StrongholdBootRunner.kt" to "stronghold/StrongholdCells.kt",
    "boot/TempleBootRunner.kt" to "faction/temple/TempleSites.kt",
    "boot/TownSignBootRunner.kt" to "townworks/sign/TownSigns.kt",
    "boot/WaterBootRunner.kt" to "water/WaterJournal.kt",
    "boot/WildSpawnerBootRunner.kt" to "spawn/ecs/WildDens.kt",
    "boot/WorldBossLairBootRunner.kt" to "worldboss/WorldBossLairService.kt",
    "reliquary/ReliquaryBootRunner.kt" to "reliquary/ReliquaryBoxes.kt",
    "settlement/TownBootRunner.kt" to "settlement/CitySigns.kt",
  )

  /**
   * By-cell runners with no loader of their own: saved entities come in through `CellLoad` itself, and a
   * player's bestia changes nodes by handoff, never through the database while the world runs.
   */
  private val loadedAnotherWay = setOf(
    "boot/EntityLoaderBootRunner.kt",
    "boot/PlayerBestiaSpawnBootRunner.kt",
  )

  @Test
  fun `what a boot loads by cell can also be loaded while the world runs`() {
    val root = Path.of("src/main/kotlin/net/bestia/zone")
    val byCell = bootRunners()
      .filter { (file, text) -> "ownedCells." in text || file in byCellInItsService }
      .map { (file, _) -> file }

    assertEquals((loadsItsCellsAtRuntime.keys + loadedAnotherWay).sorted(), byCell.sorted())

    val notALoader = loadsItsCellsAtRuntime.values.filterNot { "CellLoader" in root.resolve(it).readText() }
    assertEquals(emptyList(), notALoader)
  }

  private fun bootRunners(): List<Pair<String, String>> {
    val root = Path.of("src/main/kotlin/net/bestia/zone")

    return Files.walk(root).use { paths ->
      paths.filter { it.name.endsWith("BootRunner.kt") }
        .map { it.relativeTo(root).invariantSeparatorsPathString to it.readText() }
        .toList()
    }
  }
}
