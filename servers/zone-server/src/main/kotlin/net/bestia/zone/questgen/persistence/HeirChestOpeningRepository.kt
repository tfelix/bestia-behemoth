package net.bestia.zone.questgen.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface HeirChestOpeningRepository : JpaRepository<HeirChestOpening, Long> {

  fun existsByDynastyAndMasterId(dynasty: Int, masterId: Long): Boolean
}
