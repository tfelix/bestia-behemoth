package net.bestia.zone.faction.temple

import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestObjective
import net.bestia.zone.quest.QuestOrigin
import net.bestia.zone.quest.QuestService
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/**
 * A temple is built in phases, each with its own materials (factions.md#raising-a-temple). Each phase is a shared
 * quest the Order's members bring the materials for; work on the site may only go as far as the delivered phases.
 */
@Component
class TemplePhases(
  private val quests: QuestService,
  private val items: ItemTemplateRegistry,
  private val config: FactionConfig,
  private val clock: Clock = Clock.systemUTC(),
) {

  val count: Int
    get() {
      return config.temples.phases.size
    }

  /** The share of the work [delivered] phases unlock. */
  fun capOf(delivered: Int): Float {
    return delivered.toFloat() / count
  }

  /** The item ids and amounts [phase] asks for. An identifier the item catalogue does not know asks for nothing. */
  fun materialsOf(phase: Int, citadel: Boolean = false): Map<Long, Int> {
    val phases = if (citadel) config.temples.citadelPhases else config.temples.phases
    return phases[phase].entries.mapNotNull { (identifier, amount) -> items.idOf(identifier)?.let { it to amount } }.toMap()
  }

  /** Off the tick: the shared quest that asks for [phase]'s materials at [temple]. @return its id */
  fun open(temple: Temple, phase: Int): Long {
    val target = WorldTarget.temple(temple.siteStructureId)
    val draft = QuestDraft(
      origin = QuestOrigin.ORDER,
      title = TextRef("QUEST_${if (temple.citadel) "CITADEL" else "TEMPLE"}_TITLE_${temple.faction.name}", mapOf("phase" to TextArg.Number(phase + 1L))),
      suggestedLevel = config.minSwearLevel,
      // The site crumbles first if nobody works on it; the deadline only has to outlast any real build.
      deadline = clock.instant().plus(QUEST_SPAN),
      objectives = materialsOf(phase, temple.citadel).map { (itemId, amount) ->
        val text = TextRef("QUEST_TEMPLE_BRING", mapOf("amount" to TextArg.Number(amount.toLong()), "item" to TextArg.Item(itemId)))
        QuestObjective(ObjectiveKind.BRING, ObjectiveScope.SHARED, amount, itemId = itemId, target = target, text = text)
      },
      rewards = emptyList(),
      issuer = temple.faction.label,
    )

    return quests.create(draft).id
  }

  private companion object {
    val QUEST_SPAN: Duration = Duration.ofDays(365)
  }
}
