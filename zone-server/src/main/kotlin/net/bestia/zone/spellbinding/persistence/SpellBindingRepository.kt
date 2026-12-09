package net.bestia.zone.spellbinding.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface SpellBindingRepository : JpaRepository<SpellBindingRow, Long> {

  fun findAllByMasterIdOrderByBoundAt(masterId: Long): List<SpellBindingRow>

  fun findByItemInstanceId(itemInstanceId: Long): SpellBindingRow?
}
