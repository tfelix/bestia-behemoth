package net.bestia.zone.pantheon

import net.bestia.worldgen.core.Domain
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.pantheon.blessing.PatronBlessing
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Service

/**
 * A town's god blesses each master once a Bestia day, more strongly while the town keeps its feast. A forgotten god
 * the town took in blesses alongside it, at the everyday strength. A god's idol outside any town blesses whoever prays
 * there too, once a day for each idol.
 */
@Service
class PatronBlessings(
  private val patrons: TownPatrons,
  private val statusEffects: StatusEffectService,
  private val clock: BestiaClock,
  private val secondPatrons: SecondPatrons,
  private val feasts: FeastDays = FeastDays.NONE,
) {

  enum class Outcome { BLESSED, BLESSED_FOR_FEAST, ALREADY_TODAY, IN_FAVOUR, NO_GOD }

  /** Days are kept one at a time: yesterday's blessings no longer matter. */
  private var day = -1L
  private val blessedToday = HashSet<Blessed>()

  fun bless(world: World, master: EntityId, settlement: Int): Outcome {
    val patron = patrons.of(settlement) ?: return Outcome.NO_GOD
    val feast = feasts.isPatronFeast(settlement, today())
    val outcome = blessWith(world, master, patron.domain, feast) { masterId -> Blessed(masterId, settlement.toLong(), atIdol = false) }
    // The feast is the town's own god's.
    secondPatrons.of(settlement)?.let { second ->
      blessWith(world, master, second.domain, feast = false) { masterId -> Blessed(masterId, settlement.toLong(), atIdol = false, second = true) }
    }

    return outcome
  }

  /** No town keeps a feast at an idol in the wild, so it blesses at the everyday strength. */
  fun blessAtIdol(world: World, master: EntityId, idol: Long, domain: Domain): Outcome {
    return blessWith(world, master, domain, feast = false) { masterId -> Blessed(masterId, idol, atIdol = true) }
  }

  private fun blessWith(world: World, master: EntityId, domain: Domain, feast: Boolean, keyOf: (Long) -> Blessed): Outcome {
    val masterId = world.get(master, Master::class)?.masterId ?: return Outcome.NO_GOD
    val today = today()
    if (today != day) {
      day = today
      blessedToday.clear()
    }
    val key = keyOf(masterId)
    if (!blessedToday.add(key)) return Outcome.ALREADY_TODAY

    val level = if (feast) PatronBlessing.FEAST_LEVEL else PatronBlessing.EVERYDAY_LEVEL
    // A master in the god's favour holds more than a priest can give, and keeps the day's blessing for later.
    if (!statusEffects.applyEffect(world, master, DomainCustoms.of(domain).blessing.effect, level)) {
      blessedToday.remove(key)
      return Outcome.IN_FAVOUR
    }

    return if (feast) Outcome.BLESSED_FOR_FEAST else Outcome.BLESSED
  }

  private fun today(): Long {
    return clock.now().absoluteDay.toLong()
  }

  /**
   * @param place a town's index, or an idol's packed position
   * @param second true for the blessing of the god a town took in besides its own
   */
  private data class Blessed(val masterId: Long, val place: Long, val atIdol: Boolean, val second: Boolean = false)
}
