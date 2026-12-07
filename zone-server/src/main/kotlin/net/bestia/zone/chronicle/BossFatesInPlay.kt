package net.bestia.zone.chronicle

import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.chronicle.persistence.WorldFactRepository
import net.bestia.zone.world.WorldRecreatedEvent
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import org.springframework.transaction.event.TransactionalEventListener
import java.util.concurrent.ConcurrentHashMap

/**
 * The last thing play did to each world boss, kept in memory so what townsfolk say can follow it on the tick.
 * Who listens is told by [BossFateChangedEvent] once a new fate is committed.
 */
@Service
class BossFatesInPlay(
  private val facts: WorldFactRepository,
  private val events: ApplicationEventPublisher,
) {

  /** @param by the name of the master who did it, when a master did */
  data class Fate(val kind: EventKind, val by: String?)

  private val byMonster = ConcurrentHashMap<Int, Fate>()

  fun of(monster: Int): Fate? = byMonster[monster]

  @EventListener(ApplicationReadyEvent::class)
  fun onReady() {
    facts.findAllBySubjectTypeOrderById(ActorType.MONSTER).forEach { byMonster[it.subjectIndex] = Fate(it.kind, it.byMasterName) }
  }

  @TransactionalEventListener
  fun onWorldFact(event: WorldFactRecordedEvent) {
    val monster = event.actors.first().takeIf { it.type == ActorType.MONSTER }?.index ?: return
    byMonster[monster] = Fate(event.kind, event.by?.name)
    events.publishEvent(BossFateChangedEvent(monster))
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    byMonster.clear()
  }
}
