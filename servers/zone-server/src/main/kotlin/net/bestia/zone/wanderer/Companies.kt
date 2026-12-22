package net.bestia.zone.wanderer

import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.wanderer.persistence.StoredCompany
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase
import net.bestia.zone.wanderer.persistence.StoredCompanyRepository
import net.bestia.zone.world.WorldRecreatedEvent
import org.springframework.context.event.EventListener
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * Every company's state: stored in the database, which all nodes share, and read from memory. Whatever another
 * node changed is seen with the next [refresh].
 */
@Component
class Companies(
  private val catalogue: WandererCatalogue,
  private val repository: StoredCompanyRepository,
) {

  private val states = ConcurrentHashMap<String, CompanyState>()

  /** From memory, so the tick may ask. */
  fun states(): Collection<CompanyState> {
    return states.values
  }

  /** From memory, so the tick may ask. */
  fun stateOf(companyId: String): CompanyState? {
    return states[companyId]
  }

  /** Known at once in memory, so nobody comes back while the death is being stored. The caller stores it. */
  fun brokeUp(companyId: String, member: String, at: GroundRoute.Point) {
    states.computeIfPresent(companyId) { _, state -> state.brokenUpBy(member, at) }
  }

  /** Reads what the database says now. Off the tick. */
  fun refresh() {
    val stored = repository.findAll().associateBy { it.companyId }
    states.keys.retainAll(stored.keys)
    stored.values.forEach(::remember)
  }

  /** The stored company, for a caller that hands it back to [save]. Off the tick. */
  fun load(companyId: String): StoredCompany? {
    return repository.findById(companyId).orElse(null)
  }

  /** @throws OptimisticLockingFailureException when somebody else changed the company since it was loaded */
  fun save(stored: StoredCompany) {
    remember(repository.saveAndFlush(stored))
  }

  /**
   * Loads, changes and saves a company, again when somebody else was faster. Off the tick.
   *
   * @param change returns false to leave the company as it is
   * @return whether it was changed
   */
  fun change(companyId: String, change: (StoredCompany) -> Boolean): Boolean {
    repeat(ATTEMPTS - 1) {
      try {
        return changeOnce(companyId, change)
      } catch (_: OptimisticLockingFailureException) {
        // Loaded anew by the next round.
      }
    }

    return changeOnce(companyId, change)
  }

  private fun changeOnce(companyId: String, change: (StoredCompany) -> Boolean): Boolean {
    val stored = load(companyId) ?: return false
    if (!change(stored)) return false
    save(stored)

    return true
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    states.clear()
  }

  private fun remember(stored: StoredCompany) {
    val company = catalogue.company(stored.companyId) ?: return
    states.compute(stored.companyId) { _, known ->
      // A read that began before a death was stored must not bring the company back for a moment.
      val isOutdated = known?.phase == Phase.BROKEN_UP && stored.phase != Phase.BROKEN_UP
      if (isOutdated) known else CompanyState.of(company, stored)
    }
  }

  private companion object {
    const val ATTEMPTS = 5
  }
}
