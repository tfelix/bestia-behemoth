package net.bestia.zone.pantheon.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface TempleDeedRepository : JpaRepository<TempleDeed, Long> {
  fun existsByMasterIdAndQuestIdAndKindAndSubject(masterId: Long, questId: Long, kind: TempleDeed.Kind, subject: Long): Boolean
  fun findAllByMasterIdAndQuestIdAndKindAndCountedFalse(masterId: Long, questId: Long, kind: TempleDeed.Kind): List<TempleDeed>
}
