package net.bestia.worldgen.place

import net.bestia.worldgen.civ.SettlementChannels
import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.core.SiteKind
import net.bestia.worldgen.core.SiteRecord
import net.bestia.worldgen.core.World
import net.bestia.worldgen.history.Names
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d

/**
 * Names summits, and lets local history name them first.
 *
 * The order is the one [RegionNaming] uses one scale up: a hill called after what happened on it says more
 * than one called after what it looks like. So a top near a figure's tomb is that figure's, a top over a
 * battlefield, abbey or ruined town is named for it, a hill above a living village may carry the village's
 * name, and only the rest get a name from the culture's own words.
 *
 * Uniqueness is local, as for regions: no two summits within [UNIQUE_REACH_METRES] share a name.
 */
internal object SummitNaming {

  /** A site this close to a top is part of its story. */
  private const val HISTORY_REACH_METRES = 2500.0

  /** A village this close may lend a hill its name; one in two do. */
  private const val TOWN_REACH_METRES = 3000.0
  private const val TOWN_NAME_SHARE = 0.5

  /** The nearest settlement within this reach decides whose words name a top. */
  private const val CULTURE_REACH_METRES = 25_000.0

  private const val UNIQUE_REACH_METRES = 20_000.0

  private const val ATTEMPTS = 24

  /** Sites whose story a nearby summit takes its name from. */
  private val NAMING_SITES = setOf(
    SiteKind.TOMB, SiteKind.BATTLEFIELD, SiteKind.MONASTERY, SiteKind.LIGHTHOUSE, SiteKind.FORT,
    SiteKind.MONUMENT, SiteKind.SHRINE, SiteKind.RUIN, SiteKind.ASH_RUIN
  )

  private const val NAME_KEY = 0x53756D6DL
  private const val FORM_SALT = 0x46L
  private const val TOWN_SALT = 0x54L

  fun nameAll(world: World, tops: List<Summits.Top>): List<Summit> {
    val towns = townsOf(world)
    val siteOf = nearestTopOfEachSite(world, tops)
    val named = ArrayList<Summit>()

    for (top in tops) {
      val seed = Names.seedOf(world.config.seed, NAME_KEY, top.cellX.toLong(), top.cellY.toLong())
      val culture = towns.filter { it.founded && it.position.distanceTo(top.position) < CULTURE_REACH_METRES }
        .minByOrNull { it.position.distanceTo(top.position) }?.culture ?: -1
      val form = top.kind.forms[pickIndex(top.kind.forms.size, seed, FORM_SALT)]
      val taken = named.filter { it.position.distanceTo(top.position) < UNIQUE_REACH_METRES }.map { it.name }.toSet()

      val draft = Draft(top, seed, culture, form.replaceFirstChar { it.uppercase() })
      named += siteOf[top]?.let { fromHistory(world, towns, draft, it) }?.takeIf { it.name !in taken }
        ?: fromTown(towns, draft)?.takeIf { it.name !in taken }
        ?: descriptive(draft, form, taken)
    }
    return named
  }

  /**
   * Each history site names at most one summit, the nearest within reach: an abbey gives its name to the hill
   * above it, not to every hill in the valley. A top near two sites takes the nearer.
   */
  private fun nearestTopOfEachSite(world: World, tops: List<Summits.Top>): Map<Summits.Top, SiteRecord> {
    val siteOf = HashMap<Summits.Top, SiteRecord>()
    for (site in world.chronicle.sites) {
      if (site.kind !in NAMING_SITES) continue
      val top = tops.filter { it.position.distanceTo(site.position) < HISTORY_REACH_METRES }
        .minByOrNull { it.position.distanceTo(site.position) } ?: continue
      val held = siteOf[top]
      if (held == null || held.position.distanceTo(top.position) > site.position.distanceTo(top.position)) siteOf[top] = site
    }
    return siteOf
  }

  private fun fromHistory(world: World, towns: List<Town>, draft: Draft, site: SiteRecord): Summit? {
    val chronicle = world.chronicle

    val figure = chronicle.figures.getOrNull(site.figure)
    if (site.kind == SiteKind.TOMB && figure != null) {
      val culture = chronicle.civs.getOrNull(figure.civ)?.cultureIndex ?: draft.culture.coerceAtLeast(0)
      val name = "${Names.given(figure.nameSeed, culture)}'s ${draft.form}"
      return draft.summit(name, namedForSite = site.index, namedForFigure = figure.index)
    }

    // A ruin is remembered by the town that stood there.
    if (site.kind == SiteKind.RUIN || site.kind == SiteKind.ASH_RUIN) {
      val town = towns.firstOrNull { it.index == site.settlement }?.name ?: return null
      return draft.summit("$town ${draft.form}", namedForSite = site.index, namedForSettlement = site.settlement)
    }

    return draft.summit("${wordOf(site)} ${draft.form}", namedForSite = site.index)
  }

  /** The word a site lends a summit, from the English toponymy of Battle Hill, Abbey Crag and Beacon Tor. */
  private fun wordOf(site: SiteRecord): String {
    return when (site.kind) {
      SiteKind.BATTLEFIELD -> "Battle"
      SiteKind.MONASTERY -> "Abbey"
      SiteKind.LIGHTHOUSE -> "Beacon"
      SiteKind.FORT -> "Watch"
      SiteKind.MONUMENT -> "Monument"
      SiteKind.SHRINE -> Names.siteForm(site.kind, site.faction).replaceFirstChar { it.uppercase() }
      else -> "Barrow"
    }
  }

  private fun fromTown(towns: List<Town>, draft: Draft): Summit? {
    if (draft.top.kind != SummitKind.HILL) return null
    if (GenRng.hashUnit(draft.seed, TOWN_SALT) >= TOWN_NAME_SHARE) return null

    val town = towns.filter { it.founded && it.name != null && it.position.distanceTo(draft.top.position) < TOWN_REACH_METRES }
      .minByOrNull { it.position.distanceTo(draft.top.position) } ?: return null
    return draft.summit("${town.name} ${draft.form}", namedForSettlement = town.index)
  }

  /** A stem-and-form name no nearby summit carries yet; see `RegionNaming.descriptive` for the give-up rule. */
  private fun descriptive(draft: Draft, form: String, taken: Set<String>): Summit {
    for (attempt in 0 until ATTEMPTS) {
      val rolled = if (attempt == 0) draft.seed else Names.seedOf(draft.seed, attempt.toLong())
      val plain = Names.region(rolled, draft.culture, form)
      if (plain !in taken) return draft.summit(plain)
    }
    return draft.summit(Names.region(draft.seed, draft.culture, form, epithet = true))
  }

  private fun townsOf(world: World): List<Town> {
    val chronicle = world.chronicle
    return world.features.all().filterIsInstance<PointMarker>()
      .filter { it.kind == FeatureKind.SETTLEMENT }
      .map { marker ->
        val index = marker.attribute(SettlementChannels.INDEX).toInt()
        val culture = marker.attribute(SettlementChannels.CULTURE).toInt()
        val record = chronicle.settlements.getOrNull(index)
        val name = record?.nameSeed?.takeIf { it != 0L }?.let { Names.place(it, culture) }
        Town(index, culture, marker.position, name, record?.wasFounded == true)
      }
  }

  private fun pickIndex(size: Int, seed: Long, salt: Long): Int {
    return (GenRng.hash(seed, salt) ushr 1).mod(size.toLong()).toInt()
  }

  private class Town(val index: Int, val culture: Int, val position: Vec2d, val name: String?, val founded: Boolean)

  private class Draft(val top: Summits.Top, val seed: Long, val culture: Int, val form: String) {

    fun summit(name: String, namedForSite: Int = -1, namedForFigure: Int = -1, namedForSettlement: Int = -1): Summit {
      return Summit(
        position = top.position,
        height = top.height,
        relief = top.relief,
        kind = top.kind,
        name = name,
        nameSeed = seed,
        cultureIndex = culture,
        namedForSite = namedForSite,
        namedForFigure = namedForFigure,
        namedForSettlement = namedForSettlement
      )
    }
  }
}
