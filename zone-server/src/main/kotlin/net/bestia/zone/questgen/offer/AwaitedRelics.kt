package net.bestia.zone.questgen.offer

import net.bestia.worldgen.core.ThreadKind
import net.bestia.zone.chronicle.ArtifactWhereabouts
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.chronicle.WorldFactRecordedEvent
import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.world.WorldService
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener
import java.util.concurrent.ConcurrentHashMap

/**
 * The artifacts each town wants back that some master carries now, so its people offer to buy them. An artifact
 * that lies lost or rests in another temple cannot be brought, so the town does not ask about it. Read on the tick,
 * refreshed off it whenever an artifact moves.
 */
@Component
class AwaitedRelics(
  private val chronicle: LivingChronicle,
  private val worldService: WorldService,
) {

  class Awaited(val artifact: Int, val name: TextArg)

  private val byTown = ConcurrentHashMap<Int, List<Awaited>>()

  fun awaitedIn(town: Int): List<Awaited> {
    return byTown[town].orEmpty()
  }

  @EventListener(ApplicationReadyEvent::class)
  fun onReady() {
    refresh()
  }

  @TransactionalEventListener
  fun onWorldFact(event: WorldFactRecordedEvent) {
    refresh()
  }

  fun refresh() {
    if (!worldService.isLoaded) {
      return
    }
    val generated = worldService.generated.world.chronicle
    val awaited = chronicle.openThreads()
      .filter { it.kind == ThreadKind.ARTIFACT_AWAY }
      .filter { chronicle.whereaboutsOf(it.actors.first().index) is ArtifactWhereabouts.WithMaster }
      .groupBy({ it.actors[HOME_ACTOR].index }) { thread ->
        val artifact = thread.actors.first().index
        Awaited(artifact, TextArg.Name(ChronicleNames.artifactOf(generated, artifact).orEmpty()))
      }
    byTown.keys.retainAll(awaited.keys)
    byTown.putAll(awaited)
  }

  private companion object {
    /** An ARTIFACT_AWAY thread names the artifact, then the town that wants it back. */
    const val HOME_ACTOR = 1
  }
}
