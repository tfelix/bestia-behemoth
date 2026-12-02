package net.bestia.zone.blackboard.persistence

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface CommissionExpRecordRepository : JpaRepository<CommissionExpRecord, Long> {

  fun findByMasterIdAndQuestId(masterId: Long, questId: Long): CommissionExpRecord?

  fun findAllByMasterIdAndPaidAtAfterOrderByPaidAt(masterId: Long, after: Instant): List<CommissionExpRecord>

  fun deleteAllByPaidAtBefore(before: Instant)
}
