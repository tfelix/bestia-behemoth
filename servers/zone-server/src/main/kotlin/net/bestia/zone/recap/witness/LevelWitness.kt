package net.bestia.zone.recap.witness

import net.bestia.zone.battle.ecs.level.MasterLevelObserver
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.profession.Professions
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

@Component
class LevelWitness(private val gameLog: GameLog) : MasterLevelObserver {

  override val reads: ComponentClassSet = setOf(Master::class, Professions::class)

  override fun onLevelReached(world: World, masterEntityId: EntityId, level: Int) {
    val masterId = world.get(masterEntityId, Master::class)?.masterId ?: return
    val strongest = world.get(masterEntityId, Professions::class)?.held?.firstOrNull()
    gameLog.record(GameEvent(GameEventKind.LEVEL_UP, masterId, amount = level.toLong(), detail = strongest?.name))
  }
}
