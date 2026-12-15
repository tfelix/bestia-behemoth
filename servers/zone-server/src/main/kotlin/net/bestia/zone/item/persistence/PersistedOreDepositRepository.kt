package net.bestia.zone.item.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface PersistedOreDepositRepository : JpaRepository<PersistedOreDeposit, Long>
