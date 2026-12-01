package net.bestia.zone.artificer.harvester

import net.bestia.zone.battle.attack.ThreadLocalRandomSource
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.prop.device.DevicePause
import net.bestia.zone.world.mana.ManaConcentrationService
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Random

/**
 * Moves a Mana Harvester on to [now]: finishes every crystal that is due, in order, and starts the next while
 * there is dust and room. Called once a second by [HarvesterSystem] and whenever the owner touches it, so the window
 * always shows the harvester as it stands. A long downtime is caught up crystal by crystal: each one starts when the
 * last was done, not when the server came back.
 *
 * Every crystal grown takes its mana out of the land around the harvester; the same goes back when a waiting crystal
 * shatters ([shatter]).
 */
@Component
class HarvesterWork(
  private val harvesters: Harvesters,
  private val growth: HarvesterGrowth,
  private val config: HarvesterConfig,
  private val mana: ManaConcentrationService,
  private val items: ItemTemplateRegistry,
  private val random: Random = ThreadLocalRandomSource,
  private val clock: Clock = Clock.systemUTC(),
) {

  /** The item ids of the crystal ladder, lowest first; resolved late, as the catalogue loads after the beans. */
  private val crystalIds: List<Long> by lazy {
    HarvesterGrowth.CRYSTALS.map { requireNotNull(items.idOf(it)) { "items.yml has no $it for the Mana Harvester" } }
  }

  val seedIds: List<Long> get() = HarvesterGrowth.SEEDS.mapNotNull(items::idOf)

  val crystalIdsLowestFirst: List<Long> get() = crystalIds

  /**
   * Brings [harvester] standing at [at] up to now and stores it.
   *
   * @return the harvester as it is now, and whether anything changed that its owner should see
   */
  fun advance(harvester: Harvester, at: Vec3L): Pair<Harvester, Boolean> {
    val now = clock.instant()
    var current = harvester
    var changed = false
    var guard = CATCH_UP_LIMIT

    while (current.isGrowing && guard-- > 0) {
      val doneAt = current.jobDueAt!!
      if (doneAt.isAfter(now)) break

      // The next crystal starts the moment this one was done, so a downtime is caught up as if it never happened.
      current = start(finish(current, at), at, from = doneAt)
      changed = true
    }

    val started = start(current, at, from = now)
    if (started != current) {
      current = started
      changed = true
    }

    if (changed) harvesters.put(current)

    return current to changed
  }

  /** Why the harvester stands still, or [DevicePause.NONE] while it grows or waits only on time. */
  fun pauseOf(harvester: Harvester, at: Vec3L): DevicePause = when {
    harvester.isGrowing -> DevicePause.NONE
    harvester.trayAmount >= config.trayCapacity -> DevicePause.OUTPUT_FULL
    harvester.seedAmount <= 0 -> DevicePause.NO_INPUT
    growth.secondsPerCrystal(mana.densityAt(at), harvester.rank) == null -> DevicePause.NO_MANA
    else -> DevicePause.NONE
  }

  /**
   * The mana a knocked-down harvester lets go: every waiting crystal and the one growing shatter where it stood.
   * The dust is lost with it.
   */
  fun shatter(harvester: Harvester, at: Vec3L) {
    var motes = 0.0
    harvester.tray.forEach { (itemId, amount) -> motes += growth.motesOf(tierOf(itemId)) * amount }
    if (harvester.isGrowing) motes += growth.motesOf(0)

    if (motes > 0.0) mana.release(at, motes, config.drainRadiusMetres)
    harvesters.remove(harvester.structureId)
  }

  /** The ladder index of a crystal item, 0 for anything not on it. */
  fun tierOf(itemId: Long): Int = crystalIds.indexOf(itemId).coerceAtLeast(0)

  /** The crystal that was growing is done: it goes into the tray and takes its mana from the land. */
  private fun finish(harvester: Harvester, at: Vec3L): Harvester {
    val density = mana.densityAt(at)
    val seed = items.identifierOf(harvester.jobSeedItemId) ?: HarvesterGrowth.SEEDS.first()
    val tier = growth.rollTier(random, harvester.rank, density, seed)
    val amount = if (growth.growsTwo(random, harvester.rank)) 2 else 1
    val fits = amount.coerceAtMost(config.trayCapacity - harvester.trayAmount).coerceAtLeast(0)

    mana.release(at, -growth.motesOf(tier) * fits, config.drainRadiusMetres)

    return harvester.withCrystal(crystalIds[tier], fits).idle()
  }

  /**
   * Takes one seed and starts a crystal [from] then, if there is dust, room in the tray and mana to draw. Otherwise
   * the harvester is returned as it was.
   */
  private fun start(harvester: Harvester, at: Vec3L, from: Instant): Harvester {
    if (harvester.isGrowing || harvester.seedAmount <= 0 || harvester.trayAmount >= config.trayCapacity) return harvester
    val seconds = growth.secondsPerCrystal(mana.densityAt(at), harvester.rank) ?: return harvester

    val left = harvester.seedAmount - 1
    return harvester.copy(
      seedItemId = if (left > 0) harvester.seedItemId else 0L,
      seedAmount = left,
      jobSeedItemId = harvester.seedItemId,
      jobStartedAt = from,
      jobDueAt = from.plus(Duration.ofMillis((seconds * 1000).toLong())),
    )
  }

  private companion object {
    /** Crystals one advance may finish, so a broken clock cannot stall the tick. Days of downtime fit in it. */
    const val CATCH_UP_LIMIT = 10_000
  }
}
