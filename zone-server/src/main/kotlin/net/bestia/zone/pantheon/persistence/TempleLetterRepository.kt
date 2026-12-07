package net.bestia.zone.pantheon.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface TempleLetterRepository : JpaRepository<TempleLetter, Long> {
  fun findAllByMasterId(masterId: Long): List<TempleLetter>
}
