package net.bestia.zone.wanderer

import net.bestia.zone.master.MasterDependents
import net.bestia.zone.wanderer.persistence.AcquaintanceRepository
import org.springframework.stereotype.Component

@Component
class AcquaintanceMasterDependents(private val acquaintances: AcquaintanceRepository) : MasterDependents {

  override fun deleteFor(masterId: Long) {
    acquaintances.deleteAll(acquaintances.findAllByMasterId(masterId))
  }
}
