package net.bestia.zone.artificer.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface HarvesterRowRepository : JpaRepository<HarvesterRow, Long>
