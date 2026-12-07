package net.bestia.zone.pantheon.deed

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.pantheon.TempleRequests
import net.bestia.zone.pantheon.persistence.TempleDeed
import net.bestia.zone.pantheon.persistence.TempleDeedRepository
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * The deeds a temple's priest counts in place of its god's good, while the temple asks for it. A deed is noted
 * when it is done and counted when the master tells the priest. Off the tick.
 */
@Service
class TempleDeeds(
  private val repository: TempleDeedRepository,
  private val requests: TempleRequests,
  private val config: QuestgenConfig,
) {

  /** [masterId] hunted the pack of [den] near [town]. Noted for the temple's open request, once. */
  @Transactional
  fun hunted(masterId: Long, town: Int, den: Long) {
    val questId = requests.openOf(town)?.questId ?: return
    if (repository.existsByMasterIdAndQuestIdAndKindAndSubject(masterId, questId, TempleDeed.Kind.HUNT, den)) return

    repository.save(TempleDeed(masterId = masterId, questId = questId, kind = TempleDeed.Kind.HUNT, subject = den))
    LOG.debug { "Master $masterId hunted the pack of den $den for the temple of $town" }
  }

  @Transactional(readOnly = true)
  fun hasHuntsToTell(masterId: Long, town: Int): Boolean {
    return untoldHunts(masterId, town).isNotEmpty()
  }

  /** @return the units the priest of [town] counted for every hunt the master had not told of yet */
  @Transactional
  fun tellHunts(masterId: Long, masterEntityId: EntityId, town: Int): Int {
    val hunts = untoldHunts(masterId, town)
    if (hunts.isEmpty()) return 0

    hunts.forEach { it.counted = true }
    return requests.countDeed(masterId, masterEntityId, town, hunts.size * config.templeHuntUnits)
  }

  private fun untoldHunts(masterId: Long, town: Int): List<TempleDeed> {
    val questId = requests.openOf(town)?.questId ?: return emptyList()

    return repository.findAllByMasterIdAndQuestIdAndKindAndCountedFalse(masterId, questId, TempleDeed.Kind.HUNT)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
