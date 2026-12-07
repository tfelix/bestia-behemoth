package net.bestia.zone.questgen.ending

import net.bestia.worldgen.core.DynastyRecord
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.guild.GuildInfoReader
import net.bestia.zone.guild.GuildService
import net.bestia.zone.quest.QuestStageDoneEvent
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.plan.QuestPlan
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.text.TextArg
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component

/**
 * The guild of the master who laid the blessed rubbing on the founder's tomb becomes the heir of the house: it carries
 * the house's name and arms. The claim goes into the living history, which closes the house's story for the world.
 * Runs inside the transaction that finished the quest.
 */
@Component
class HouseClaims(
  private val plans: StoredQuestPlanRepository,
  private val masters: MasterRepository,
  private val chronicle: LivingChronicle,
  private val guildInfo: GuildInfoReader,
  private val guilds: GuildService,
  private val worldService: WorldService,
) {

  @EventListener
  fun onStageDone(event: QuestStageDoneEvent) {
    if (!event.wasLast) {
      return
    }
    val plan = plans.findByQuestId(event.questId)?.plan?.takeIf { it.seed.kind == QuestSeed.Kind.HOUSE_CLAIM } ?: return
    val name = masters.findByIdOrNull(event.masterId)?.name ?: return
    chronicle.record(EventKind.HOUSE_CLAIMED, listOf(plan.seed.subject) + plan.seed.others, by = LivingChronicle.Doer(event.masterId, name))

    // A master who left the guild since claimed the house for nobody; the history still names them.
    val guild = guildInfo.guildIdOfMaster(event.masterId) ?: return
    val house = houseOf(plan.seed) ?: return
    val houseName = plan.title.args[ARG_HOUSE] as? TextArg.Name ?: return
    guilds.becomeHeirOf(guild, house.index, houseName.value, house.nameSeed)
  }

  private fun houseOf(seed: QuestSeed): DynastyRecord? {
    val history = worldService.generated.world.chronicle
    val dynasty = history.figures.getOrNull(seed.subject.index)?.dynasty ?: return null

    return history.dynasties.getOrNull(dynasty)
  }

  private companion object {
    /** The argument of the quest's title that names the house, see `HouseBindings`. */
    const val ARG_HOUSE = "house"
  }
}
