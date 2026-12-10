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
    "boot/ContentValidationBootRunner.kt" to "it checks the content this node imported",
    "boot/DialogImporterBootRunner.kt" to "content import",
    "boot/EquipmentScriptBinderBootRunner.kt" to "it binds scripts to this node's item catalogue",
    "boot/GuildSkillTreeImporterBootRunner.kt" to "content import",
    "boot/ItemEnchantmentImporterBootRunner.kt" to "content import",
    "boot/ItemImporterBootRunner.kt" to "content import",
    "boot/MasterSkillTreeImporterBootRunner.kt" to "content import",
    "boot/MobImporterBootRunner.kt" to "content import",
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
   * Runners that still load or raise for the whole world. Each must come to ask `OwnedCells`, or be named global
   * state with one owner. The list may only shrink.
   */
  private val wholeWorldForNow = setOf(
    "boot/BreedingBootRunner.kt",
    "boot/ConstructionSiteBootRunner.kt",
    "boot/ContributionBootRunner.kt",
    "boot/CorruptionBootRunner.kt",
    "boot/DenPackRestoreBootRunner.kt",
    "boot/GuildTaxCapBootRunner.kt",
    "boot/HarvesterBootRunner.kt",
    "boot/HeirloomBootRunner.kt",
    "boot/HonorBootRunner.kt",
    "boot/ManaBootRunner.kt",
    "boot/MapPoiBootRunner.kt",
    "boot/NamedPlacesBootRunner.kt",
    "boot/OmenScarBootRunner.kt",
    "boot/PlayerAuctionHouseBootRunner.kt",
    "boot/PlayerBestiaEntityIdBootRunner.kt",
    "boot/PlayerBestiaGeneticsBootRunner.kt",
    "boot/RiftBootRunner.kt",
    "boot/RouteKnowledgeBootRunner.kt",
    "boot/RumourBootRunner.kt",
    "boot/SettlementEconomyBootRunner.kt",
    "boot/SettlementFateBootRunner.kt",
    "boot/SettlementSpawnPointBootRunner.kt",
    "boot/SpellBindingBootRunner.kt",
    "boot/StatusEffectRestoreBootRunner.kt",
    "boot/TreasureBootRunner.kt",
    "boot/WardStoneBootRunner.kt",
    "boot/WorldObjectDivergenceBootRunner.kt",
    "prose/TextJobBootRunner.kt",
    "questgen/QuestPlanningBootRunner.kt",
    "text/WorldTextBootRunner.kt",
  )

  /** Runners whose service raises or loads only what lies in the node's cells; the service asks `OwnedCells`. */
  private val byCellInItsService = mapOf(
    "boot/AtonementShrineBootRunner.kt" to "atonement/ShrinesOfAtonement.kt",
    "boot/BattlefieldHauntBootRunner.kt" to "spawn/ecs/BattlefieldHaunts.kt",
    "boot/EnvoyBootRunner.kt" to "faction/envoy/Envoys.kt",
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

    assertEquals((sameOnEveryNode.keys + wholeWorldForNow).sorted(), notByCell.sorted())
  }

  @Test
  fun `a service that is said to work by cell asks which cells the node owns`() {
    val root = Path.of("src/main/kotlin/net/bestia/zone")
    val notAsking = byCellInItsService.values.filterNot { "ownedCells.owns" in root.resolve(it).readText() }

    assertEquals(emptyList(), notAsking)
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
