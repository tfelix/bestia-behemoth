package net.bestia.zone.wanderer.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface StoredCompanyRepository : JpaRepository<StoredCompany, String>
