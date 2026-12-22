package net.bestia.zone.wanderer.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface StoredDateRepository : JpaRepository<StoredDate, Long> {

  fun findAllByCompanyIdOrderByStartsAtSecond(companyId: String): List<StoredDate>
}
