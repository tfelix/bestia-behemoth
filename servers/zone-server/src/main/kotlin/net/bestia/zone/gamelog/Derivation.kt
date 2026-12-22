package net.bestia.zone.gamelog

import net.bestia.zone.gamelog.Derived.Count
import net.bestia.zone.gamelog.Derived.Ended
import net.bestia.zone.gamelog.Derived.First

/** The one place that says which events count for what in the recap. */
object Derivation {

  private val LEVEL_MILESTONES = setOf(10L, 25L, 50L, 75L, 100L)

  /** The `cause` of a [GameEventKind.CACHE_DUG] whose first finder is remembered. */
  const val SPLENDID = "SPLENDID"

  /** The subject of what a world has only one first of. */
  const val ONLY = "-"

  /** The owner of what no single master did. */
  const val NOBODY = 0L

  fun of(stamped: StampedEvent): List<Derived> {
    val event = stamped.event
    val masterId = event.masterId
    val ofMaster = if (masterId == null) ofNobody(event) else ofMaster(event, masterId)
    return ofMaster + ofGuild(event, stamped.day)
  }

  /** What a whole Order built has no one master behind it. */
  private fun ofNobody(event: GameEvent): List<Derived> {
    val highlight = when (event.kind) {
      GameEventKind.TEMPLE_BUILT -> Highlight.TEMPLE_BUILT
      GameEventKind.CITADEL_BUILT -> Highlight.CITADEL_BUILT
      else -> return emptyList()
    }
    return listOf(First(highlight, event.subject ?: ONLY, NOBODY))
  }

  private fun ofMaster(event: GameEvent, master: Long): List<Derived> {
    val subject = event.subject ?: ONLY
    val item = event.itemId?.toString() ?: ONLY

    fun count(tally: Tally, of: String = ONLY, amount: Long = 1): Derived {
      return Count(tally, master, of, amount)
    }

    fun first(highlight: Highlight, of: String = subject): Derived {
      return First(highlight, of, master, event.detail)
    }

    return when (event.kind) {
      GameEventKind.SEEN -> listOf(count(Tally.LAST_SEEN, amount = event.amount))
      GameEventKind.KILL -> listOf(count(Tally.KILLS, subject), first(Highlight.SPECIES_SLAIN))
      GameEventKind.WORLD_BOSS_SLAIN -> listOf(First(Highlight.WORLD_BOSS_SLAIN, subject, master, shared = true))
      GameEventKind.WORLD_BOSS_CAUGHT -> listOf(first(Highlight.WORLD_BOSS_CAUGHT))
      GameEventKind.DEATH -> listOf(count(Tally.DEATHS, subject))
      GameEventKind.PLAYER_KILL -> listOf(count(Tally.PLAYER_KILLS))
      GameEventKind.OUTLAW_KILL -> listOf(count(Tally.OUTLAWS_KILLED))
      GameEventKind.LEVEL_UP -> levelReached(event, master)
      GameEventKind.SKILL_LEARNED -> listOf(count(Tally.SKILL, subject, event.amount)) +
        if (event.detail == GameEventKind.SKILL_AT_MAX) listOf(First(Highlight.SKILL_MASTERED, subject, master)) else emptyList()
      GameEventKind.CATCH -> listOf(count(Tally.CAUGHT, subject), first(Highlight.SPECIES_CAUGHT))
      GameEventKind.BESTIA_HATCHED -> listOf(First(Highlight.BESTIA_BRED, ONLY, master, subject))
      GameEventKind.PERFECT_BESTIA -> listOf(First(Highlight.PERFECT_BESTIA, ONLY, master, subject))
      GameEventKind.BESTIA_LOST -> listOf(count(Tally.BESTIA_LOST, subject, event.amount))
      // One for each craft, not for each piece: a minting strikes hundreds of coins at once.
      GameEventKind.CRAFT -> listOf(count(Tally.CRAFTED, item))
      GameEventKind.RECIPE_DISCOVERED -> listOf(first(Highlight.RECIPE_DISCOVERED))
      GameEventKind.ITEM_UPGRADED -> listOf(count(Tally.UPGRADE, item, event.amount))
      GameEventKind.RARE_DROP -> listOf(count(Tally.RARE_DROP, item, event.amount))
      GameEventKind.WORK_HELD -> listOfNotNull(event.detail?.let { Derived.WorkHeld(it, master) })
      GameEventKind.STRUCTURE_BUILT -> listOf(count(Tally.BUILDINGS, subject), first(Highlight.BUILDING_RAISED))
      GameEventKind.TOWN_FOUNDED -> listOf(first(Highlight.TOWN_FOUNDED))
      GameEventKind.TOWN_DONATION -> listOf(count(Tally.TOWN_COINS, subject, event.amount))
      GameEventKind.TOWN_GREW -> listOf(first(Highlight.TOWN_GREW))
      GameEventKind.TRAVELLED -> listOf(count(Tally.METRES_WALKED, amount = event.amount))
      GameEventKind.AREA_CHARTED -> listOf(count(Tally.SQUARE_METRES_CHARTED, amount = event.amount))
      GameEventKind.PROVINCE_ENTERED -> listOf(first(Highlight.PROVINCE_ENTERED))
      GameEventKind.PROVINCE_CHARTED -> listOf(first(Highlight.PROVINCE_CHARTED))
      GameEventKind.PLACE_FOUND -> listOfNotNull(placeHighlight(event.cause)?.let { first(it) })
      GameEventKind.CACHE_DUG -> listOf(count(Tally.CACHES_DUG), First(Highlight.CACHE_DUG, ONLY, master)) +
        if (event.cause == SPLENDID) listOf(First(Highlight.SPLENDID_CACHE_DUG, ONLY, master)) else emptyList()
      GameEventKind.RELIC_FOUND -> listOf(first(Highlight.RELIC_FOUND))
      GameEventKind.EMPYRITE_SEED_FOUND -> listOf(first(Highlight.EMPYRITE_SEED_FOUND))
      GameEventKind.FACT_LEARNED -> listOf(count(Tally.FACTS_LEARNED))
      GameEventKind.STRONGBOX_FISHED -> listOf(First(Highlight.STRONGBOX_FISHED, ONLY, master))
      GameEventKind.PARCEL_DELIVERED -> listOf(count(Tally.PARCELS, amount = event.amount))
      GameEventKind.CARD_MATCH_WON -> listOf(count(Tally.CARD_WINS))
      GameEventKind.RIFT_SEALED -> listOf(count(Tally.RIFTS_SEALED))
      GameEventKind.RIFT_KINDLED -> listOf(count(Tally.RIFTS_KINDLED))
      GameEventKind.GOD_REMEMBERED -> listOf(first(Highlight.GOD_REMEMBERED))
      GameEventKind.HOUSE_CLAIMED -> listOf(first(Highlight.HOUSE_CLAIMED))
      GameEventKind.HONOR -> listOf(
        if (event.amount >= 0) count(Tally.HONOR, amount = event.amount) else count(Tally.INFAMY, amount = -event.amount)
      )
      GameEventKind.THEFT -> listOf(count(Tally.THEFTS))
      else -> emptyList()
    }
  }

  private fun levelReached(event: GameEvent, master: Long): List<Derived> {
    val level = event.amount
    val profession = event.detail?.takeIf { it.isNotBlank() }
    val counted = listOfNotNull(
      Count(Tally.LEVEL, master, ONLY, level),
      profession?.let { Count(Tally.PROFESSION, master, it, 1) },
    )
    if (level !in LEVEL_MILESTONES) return counted

    return counted + listOfNotNull(
      First(Highlight.LEVEL_REACHED, level.toString(), master),
      profession?.let { First(Highlight.PROFESSION_LEVEL_REACHED, "$it/$level", master) },
    )
  }

  private fun placeHighlight(cause: String?): Highlight? {
    return when (cause) {
      PlaceKind.RUIN.name -> Highlight.RUIN_FOUND
      PlaceKind.GRAVE.name -> Highlight.GRAVE_FOUND
      PlaceKind.BATTLEFIELD.name -> Highlight.BATTLEFIELD_FOUND
      else -> null
    }
  }

  /** Guild events name their guild as the subject, whether or not a master is behind them. */
  private fun ofGuild(event: GameEvent, day: Long): List<Derived> {
    val guildId = event.subject?.toLongOrNull() ?: return emptyList()
    val seed = event.detail?.substringBefore('/').orEmpty()
    val name = event.detail?.substringAfter('/')
    return when (event.kind) {
      GameEventKind.GUILD_FOUNDED -> listOf(First(Highlight.GUILD_FOUNDED, "$guildId", guildId, event.detail))
      GameEventKind.GUILD_LEVEL -> listOf(Count(Tally.GUILD_LEVEL, guildId, ONLY, event.amount))
      GameEventKind.STRONGHOLD_FOUNDED -> listOf(First(Highlight.STRONGHOLD_HELD, "$seed/$guildId/$day", guildId, name))
      GameEventKind.STRONGHOLD_CAPTURED -> listOf(
        First(Highlight.STRONGHOLD_HELD, "$seed/$guildId/$day", guildId, name),
        Count(Tally.STRONGHOLDS_TAKEN, guildId, ONLY, 1),
      )
      GameEventKind.STRONGHOLD_LOST -> listOf(Ended(Highlight.STRONGHOLD_HELD, "$seed/$guildId/%"))
      GameEventKind.TOWN_FELL -> listOf(Ended(Highlight.TOWN_FOUNDED, event.subject))
      else -> emptyList()
    }
  }
}
