package net.bestia.zone.recap.witness

import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.entity.observe.KillObserver
import net.bestia.zone.entity.observe.OutlawKillObserver
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

@Component
class FightWitness(
  private val catalogue: BestiaCatalogue,
  private val gameLog: GameLog,
) : KillObserver, OutlawKillObserver {

  override val reads: ComponentClassSet = setOf(Master::class)
  override val writes: ComponentClassSet = emptySet()

  /** A master is counted by the node that simulates it, so no kill counts twice. */
  override val countsOnTheMaster: Boolean = true

  override fun onKill(world: World, kill: KillFact) {
    val isWorldBoss = catalogue.find(kill.speciesId)?.worldBoss == true
    val species = kill.speciesId.toString()
    for (entityId in kill.creditedMasters) {
      val masterId = world.get(entityId, Master::class)?.masterId ?: continue
      gameLog.record(
        GameEvent(GameEventKind.KILL, masterId, subject = species, amount = kill.level.toLong(), at = kill.position)
      )
      if (isWorldBoss) {
        gameLog.record(GameEvent(GameEventKind.WORLD_BOSS_SLAIN, masterId, subject = species, at = kill.position))
      }
    }
  }

  override fun onOutlawKilled(world: World, killerMasterEntityId: EntityId, victimMasterEntityId: EntityId) {
    val killer = world.get(killerMasterEntityId, Master::class)?.masterId ?: return
    val victim = world.get(victimMasterEntityId, Master::class)?.masterId
    gameLog.record(GameEvent(GameEventKind.OUTLAW_KILL, killer, otherMasterId = victim))
  }
}
