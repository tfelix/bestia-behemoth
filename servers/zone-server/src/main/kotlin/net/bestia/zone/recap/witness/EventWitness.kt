package net.bestia.zone.recap.witness

import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.capture.BestiaCapturedEvent
import net.bestia.zone.chronicle.WorldFactRecordedEvent
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.prop.PlayerStructureDestroyedEvent
import net.bestia.zone.session.MasterPresenceChangedEvent
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.worldevent.rift.RiftKindledEvent
import net.bestia.zone.worldevent.rift.RiftSealedEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/** Logs what the game already announces as an event. */
@Component
class EventWitness(
  private val catalogue: BestiaCatalogue,
  private val worldService: WorldService,
  private val world: WorldView,
  private val masters: MasterEntityResolver,
  private val gameLog: GameLog,
) {

  @EventListener
  fun onPresence(event: MasterPresenceChangedEvent) {
    gameLog.record(GameEvent(if (event.online) GameEventKind.SESSION_START else GameEventKind.SESSION_END, event.masterId))
  }

  @EventListener
  fun onCaptured(event: BestiaCapturedEvent) {
    val species = event.speciesId.toString()
    gameLog.record(
      GameEvent(GameEventKind.CATCH, event.masterId, subject = species, amount = event.level.toLong(), at = event.at)
    )
    if (catalogue.find(event.speciesId)?.worldBoss == true) {
      gameLog.record(GameEvent(GameEventKind.WORLD_BOSS_CAUGHT, event.masterId, subject = species, at = event.at))
    }
  }

  @EventListener
  fun onStructureDestroyed(event: PlayerStructureDestroyedEvent) {
    gameLog.record(
      GameEvent(
        GameEventKind.STRUCTURE_LOST, null, subject = event.kind.name, detail = "structure ${event.structureId}",
        at = event.position,
      )
    )
  }

  @EventListener
  fun onRiftSealed(event: RiftSealedEvent) {
    event.sealerEntityId?.let { logRift(GameEventKind.RIFT_SEALED, it, event.riftId, event.at) }
  }

  @EventListener
  fun onRiftKindled(event: RiftKindledEvent) {
    logRift(GameEventKind.RIFT_KINDLED, event.kindlerEntityId, event.riftId, event.at)
  }

  /** Posted, because a system that publishes the event has not declared that it reads the master. */
  private fun logRift(kind: GameEventKind, by: EntityId, riftId: Long, at: Vec3L?) {
    world.post {
      val masterId = masters.masterEntityOf(this, by)?.let { get(it, Master::class) }?.masterId ?: return@post
      gameLog.record(GameEvent(kind, masterId, subject = "$riftId", at = at))
    }
  }

  @EventListener
  fun onWorldFact(event: WorldFactRecordedEvent) {
    val by = event.by
    if (event.kind != EventKind.GOD_REMEMBERED || by == null) return

    val god = event.actors.first().index
    val remembered = GameEvent(GameEventKind.GOD_REMEMBERED, by.masterId, subject = "$god", detail = godNameOf(event, god))
    afterCommit { gameLog.record(remembered) }
  }

  /** As the town that remembered the god calls it. */
  private fun godNameOf(event: WorldFactRecordedEvent, god: Int): String? {
    val chronicle = worldService.generated.world.chronicle
    val town = event.actors.firstOrNull { it.type == ActorType.SETTLEMENT }?.index ?: return null
    return ChronicleNames.deityOf(chronicle, god, ChronicleNames.cultureOfSettlement(chronicle, town))
  }
}
