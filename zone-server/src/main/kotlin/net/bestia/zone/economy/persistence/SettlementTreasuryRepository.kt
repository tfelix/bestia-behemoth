package net.bestia.zone.economy.persistence

import org.springframework.data.jpa.repository.JpaRepository

/** `findAll()` for the boot load: one row per town that has traded or been balanced, a few hundred at most. */
interface SettlementTreasuryRepository : JpaRepository<SettlementTreasury, Int>
