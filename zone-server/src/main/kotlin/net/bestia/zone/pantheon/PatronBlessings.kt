package net.bestia.zone.pantheon

import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.pantheon.blessing.PatronBlessing
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Service

/** A town's god blesses each master once a Bestia day, more strongly while the town keeps its feast. */
@Service
class PatronBlessings(
  private val patrons: TownPatrons,
  private val statusEffects: StatusEffectService,
  private val clock: BestiaClock,
  private val feasts: FeastDays = FeastDays.NONE,
) {

  enum class Outcome { BLESSED, BLESSED_FOR_FEAST, ALREADY_TODAY, IN_FAVOUR, NO_GOD }

  /** Days are kept one at a time: yesterday's blessings no longer matter. */
  private var day = -1L
  private val blessedToday = HashSet<Pair<Long, Int>>()

  fun bless(world: World, master: EntityId, settlement: Int): Outcome {
    val patron = patrons.of(settlement) ?: return Outcome.NO_GOD
    val masterId = world.get(master, Master::class)?.masterId ?: return Outcome.NO_GOD

    val today = clock.now().absoluteDay.toLong()
    if (today != day) {
      day = today
      blessedToday.clear()
    }
    if (!blessedToday.add(masterId to settlement)) return Outcome.ALREADY_TODAY

    val feast = feasts.isPatronFeast(settlement, today)
    val level = if (feast) PatronBlessing.FEAST_LEVEL else PatronBlessing.EVERYDAY_LEVEL
    // A master in the god's favour holds more than a priest can give, and keeps the day's blessing for later.
    if (!statusEffects.applyEffect(world, master, DomainCustoms.of(patron.domain).blessing.effect, level)) {
      blessedToday.remove(masterId to settlement)
      return Outcome.IN_FAVOUR
    }

    return if (feast) Outcome.BLESSED_FOR_FEAST else Outcome.BLESSED
  }
}
