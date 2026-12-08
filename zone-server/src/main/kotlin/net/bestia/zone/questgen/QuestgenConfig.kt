package net.bestia.zone.questgen

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "questgen")
data class QuestgenConfig(

  /** Quests a town offers at once whatever its size, so a hamlet has something to tell. */
  val offersPerTown: Int = 1,

  /** One more offer for every this many people of a town. */
  val peoplePerExtraOffer: Int = 400,

  /** How many levels harder than the wild country around it a town's quests may be. */
  val levelBand: Int = 10,

  /** The hardest quest a start town offers, wherever it stands. */
  val startTownMaxLevel: Int = 15,

  /** Races for a unique prize offered at once in one province, so the races are spread over the world. */
  val racesPerProvince: Int = 2,

  /** How long a quest takes work after its first master accepted it. */
  val questRunsFor: Duration = Duration.ofDays(30),

  /** A town asks for help when this share of a good's usual stock is missing, and at least so many units. */
  val shortageShare: Double = 0.5,
  val shortageMinUnits: Double = 20.0,

  /** How much of what is missing the town asks players for. The rest comes back by its own trade. */
  val shortageAskedShare: Double = 0.6,

  /** What a town pays per unit it asked for, against its market price. More than a shop pays, so it is worth the way. */
  val shortagePriceFactor: Double = 1.25,

  /** What a town rebuilds with, how much of it one building takes, and what the town pays for a unit. */
  val repairItem: String = "plank",
  val repairUnitsPerBuilding: Int = 20,
  val repairCoinsEach: Long = 15,

  /** What a master lays on each grave to let an oath of vengeance go. */
  val graveOffering: String = "bread",

  /** What a guild member takes from the tomb of an old house's founder, has blessed and lays back to claim it. */
  val tombRubbing: String = "tomb_rubbing",

  /** A slayer's shade counts as slain only this close to where its foe fell, so it cannot be lured to a town. */
  val shadeFieldRadiusMetres: Double = 80.0,

  /** What the town of the house that told of an oath thinks more of the master who settled it, either way. */
  val oathHonor: Int = 10,

  /** What the faithful of a sheltered cult sell, by item identifier, in coins: below a town's price, as they must. */
  val cultShopStock: Map<String, Long> = mapOf("holy_water" to 40, "mana_herb" to 30, "ghost_herb" to 60, "small_mana_potion" to 70),

  /** News is carried to a town at most this far from one that has heard it, and only while it is this strong. */
  val newsReachMetres: Double = 40_000.0,
  val newsMinStrength: Double = 0.5,

  /**
   * How many masters may carry the same news, and how long after the first one told it the quest stays open
   * for the others. After that the news counts as known.
   */
  val newsMaxCarriers: Int = 100,
  val newsOpenAfterFirst: Duration = Duration.ofHours(36),

  /** How many ways of asking for it the text job writes per kind of news. Each plan uses one of them. */
  val newsTextsPerKind: Int = 10,

  /** What a town thinks more of a master who brought it news, in honor. */
  val newsHonor: Int = 5,

  /**
   * How many families of a town ask for their heirloom in one week, outside the town's budget, and how long a week
   * is in real days. Each family asks each master once, so the town has new faces for a regular.
   */
  val heirloomsPerTown: Int = 3,
  val heirloomWeekDays: Long = 7,

  /**
   * An heirloom quest stays open for as long as the family waits, which is as long as the world stands. The quest
   * core wants a deadline all the same.
   */
  val heirloomRunsFor: Duration = Duration.ofDays(3650),

  /** What a town thinks more of a master who brought a family its heirloom, in honor. */
  val heirloomHonor: Int = 3,

  /** How long a master's finished heirloom quest stays in their log before it makes room. */
  val heirloomKeptInLog: Duration = Duration.ofDays(3),

  /**
   * Experience for finishing a quest: this many seconds of fighting at the quest's suggested level, but never more
   * than [expMaxLevelShare] of that level.
   */
  val expFightingSeconds: Double = 900.0,
  val expMaxLevelShare: Double = 0.35,

  /** A master who helps fill a temple earns a point of honor in its town for every so many units they gave. */
  val templeUnitsPerHonor: Int = 5,

  /**
   * While its temple asks, a town's priest counts a hunt as so many units: so many kills of one pack, close to its
   * den, for a den so near the town.
   */
  val templeHuntUnits: Int = 10,
  val templeHuntKills: Int = 5,
  val templeHuntKillReachMetres: Double = 40.0,
  val templeHuntDenReachMetres: Double = 1_500.0,

  /** How many of the temples nearest it take a temple's good in its name. Each unit counts as one. */
  val templeNeighbours: Int = 3,

  /** What a priest's letter carried to another temple counts as, in units of the good. */
  val templeLetterUnits: Int = 5,

  /** What raising a ruin's fallen idol takes: so much of this stone, and so much of its god's good. */
  val idolStoneItem: String = "cut_stone",
  val idolStoneUnits: Int = 20,
  val idolGoodsUnits: Int = 20,

  /** What each of the temples nearest a forgotten god's raised shrine takes of the god's good. */
  val godOfferingUnits: Int = 10,

  /** What a town thinks more of a master who brings its artifact home, in honor. */
  val returnHonor: Int = 15,

  /** What its home town thinks less of a master who keeps the artifact. */
  val keepHonorLoss: Int = 5,

  /** The share of its treasury a town pays for its artifact, and the most it ever pays. */
  val returnTreasuryShare: Double = 0.02,
  val returnCoinsCap: Long = 5_000,
)
