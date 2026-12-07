package net.bestia.zone.questgen.ending

import net.bestia.worldgen.core.EventKind
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStageDoneEvent
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import org.springframework.context.event.EventListener
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component

/**
 * Writes what became of an oath of vengeance into the living history, naming the master who settled it: avenged on
 * the slayer's shade, or let go at both graves. That ends the story for the world. Runs inside the transaction that
 * finished the quest.
 */
@Component
class OathEndings(
  private val plans: StoredQuestPlanRepository,
  private val quests: QuestService,
  private val masters: MasterRepository,
  private val chronicle: LivingChronicle,
) {

  @EventListener
  fun onStageDone(event: QuestStageDoneEvent) {
    if (!event.wasLast) {
      return
    }
    val seed = plans.findByQuestId(event.questId)?.plan?.seed?.takeIf { it.kind == QuestSeed.Kind.VENGEANCE } ?: return
    val name = masters.findByIdOrNull(event.masterId)?.name ?: return

    val kind = if (AVENGE in quests.choicesOf(event.masterId, event.questId)) EventKind.VENGEANCE_FULFILLED else EventKind.VENGEANCE_FORGIVEN
    chronicle.record(kind, listOf(seed.subject) + seed.others, by = LivingChronicle.Doer(event.masterId, name))
  }

  private companion object {
    /** The choice of `quest-motifs.yml` that takes the oath to the slayer's shade. */
    const val AVENGE = "avenge"
  }
}
