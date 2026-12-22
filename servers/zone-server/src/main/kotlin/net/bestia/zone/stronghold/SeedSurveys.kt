package net.bestia.zone.stronghold

import net.bestia.zone.cartography.survey.SurveyWitness
import net.bestia.zone.ecs.core.World
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import org.springframework.stereotype.Component
import kotlin.math.hypot

/** A Cartography survey that charts an awake seed discovers it for the surveyor. */
@Component
class SeedSurveys(
  private val seeds: EmpyriteSeedRegistry,
  private val discoveries: EmpyriteSeedDiscoveries,
  private val gameLog: GameLog = GameLog.SILENT,
) : SurveyWitness {

  override fun surveyed(world: World, ownerMasterId: Long, centreX: Double, centreY: Double, radiusMetres: Double) {
    seeds.awake()
      .filter { hypot(it.x - centreX, it.y - centreY) <= radiusMetres }
      .filter { discoveries.discover(ownerMasterId, it.rank) }
      .forEach {
        gameLog.record(
          GameEvent(GameEventKind.EMPYRITE_SEED_FOUND, ownerMasterId, subject = "${it.rank}", detail = it.name)
        )
      }
  }
}
