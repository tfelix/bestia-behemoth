package net.bestia.zone.wanderer.talk

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.townsfolk.conversation.ConversationSMSG
import net.bestia.zone.townsfolk.conversation.WrittenSpeakers
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import net.bestia.zone.wanderer.Companies
import net.bestia.zone.wanderer.CompanyState
import net.bestia.zone.wanderer.WandererCatalogue
import net.bestia.zone.wanderer.WandererCharacter
import net.bestia.zone.wanderer.WandererTowns
import net.bestia.zone.wanderer.ecs.Wanderer
import net.bestia.zone.wanderer.ecs.WandererBodies
import net.bestia.zone.wanderer.persistence.Acquaintance
import net.bestia.zone.wanderer.persistence.AcquaintanceRepository
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Component

/**
 * Lets players talk to written characters. The answer needs what the character remembers of the master, which is a
 * database row, so it is made off the tick and sent from there.
 */
@Component
class WandererSpeakers(
  private val catalogue: WandererCatalogue,
  private val companies: Companies,
  private val acquaintances: AcquaintanceRepository,
  private val towns: WandererTowns,
  private val bodies: WandererBodies,
  private val clock: BestiaClock,
  private val connections: ConnectionInfoService,
  private val jobs: AsyncJobExecutor,
  private val world: WorldView,
  private val out: OutMessageProcessor,
) : WrittenSpeakers {

  override fun knows(target: EntityId): Boolean {
    return wandererOf(target) != null
  }

  override fun answer(accountId: AccountId, target: EntityId, topicId: Int) {
    val wanderer = wandererOf(target) ?: return
    val character = catalogue.character(wanderer.characterId) ?: return
    val company = companies.stateOf(wanderer.companyId) ?: return
    val masterId = connections.getMasterId(accountId)
    world.post { bodies.listen(character.id) }

    jobs.submit(masterId) { say(accountId, masterId, target, character, company, topicId) }
  }

  private fun say(
    accountId: AccountId,
    masterId: Long,
    target: EntityId,
    character: WandererCharacter,
    company: CompanyState,
    topicId: Int,
  ) {
    val today = clock.now().absoluteDay.toLong()
    val known = acquaintances.findByMasterIdAndCharacterId(masterId, character.id)
    val acquaintance = known ?: Acquaintance(masterId, character.id, metOnDay = today)
    val headingTo = company.settlement?.takeIf { company.phase == Phase.TRAVELLING }?.let(towns::nameOf)

    // The whole first day, or going back to the first question would already be a second meeting.
    val isFirstMeeting = acquaintance.metOnDay == today

    val talk = WandererTalk(character, company, acquaintance, today, isFirstMeeting, headingTo)
    val node = talk.answer(topicId) ?: return
    acquaintances.save(acquaintance)

    out.sendToPlayer(accountId, ConversationSMSG(target, character.name, node))
  }

  private fun wandererOf(target: EntityId): Wanderer? {
    return world.read { get(target, Wanderer::class) }
  }
}
