package net.bestia.zone.doomsday.withering

import net.bestia.zone.config.BootCompletion
import net.bestia.zone.doomsday.DoomKind
import net.bestia.zone.doomsday.DoomStage
import net.bestia.zone.doomsday.persistence.StoredCorruptionCrystalRepository
import net.bestia.zone.doomsday.persistence.StoredDoomsday
import net.bestia.zone.doomsday.persistence.StoredDoomsdayRepository
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * What every node does for the Withering, whichever node directs the world. The directing node decides where
 * crystals stand and lets the corruption spread. Each node raises the crystals, kills the plants and saves the
 * wards of its own ground, because those are entities and props of that ground. Off the tick.
 */
@Component
class WitheringUpkeep(
  private val shared: SharedCorruption,
  private val config: WitheringConfig,
  private val rows: StoredCorruptionCrystalRepository,
  private val crystals: CorruptionCrystals,
  private val wards: WitheringWards,
  private val blight: WitheringBlight,
  private val doomsdays: StoredDoomsdayRepository,
  private val boot: BootCompletion,
) {

  @Scheduled(fixedDelay = RUN_EVERY_MS, initialDelay = RUN_EVERY_MS)
  fun run() {
    if (!boot.isComplete) return

    shared.exchange()
    // The directing node does the rest with the Withering's own step.
    if (shared.keepsField()) return

    wards.savePending()
    rows.deleteAllById(crystals.takeBroken())
    blight.killPlants()
    crystals.keep(rows.findAll(), crystalLevel())
  }

  private fun crystalLevel(): Int {
    val doom = doomsdays.findById(StoredDoomsday.ONLY).orElse(null)
    val unfolds = doom?.kind == DoomKind.WITHERING && doom.stage >= DoomStage.ONSET

    return if (unfolds) config.crystalLevelAt(doom!!.progress) else config.crystalLevelAtOnset
  }

  private companion object {
    const val RUN_EVERY_MS = 30_000L
  }
}
