package net.bestia.api.bugreport

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Shadow-bans a bug report sender, for the admin API and for GMs in the web client. */
@Service
class BugReportBanService(
  private val bans: BugReportBanRepository,
  private val reports: BugReportRepository,
  private val files: BugReportFileRepository,
) {

  /** Banning twice keeps the first reason. Also drops the account's reports that are still waiting. */
  @Transactional
  fun ban(accountId: Long, reason: String?): BugReportBan {
    val ban = bans.findById(accountId).orElse(null) ?: bans.save(BugReportBan(accountId, reason?.take(MAX_REASON_LENGTH)))
    reports.findAllByAccountIdAndStatus(accountId, BugReport.Status.PENDING).forEach {
      it.status = BugReport.Status.SHADOWED
      files.deleteAllOfReport(it.id)
    }

    return ban
  }

  private companion object {
    const val MAX_REASON_LENGTH = 255
  }
}
