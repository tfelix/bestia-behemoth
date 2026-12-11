package net.bestia.api.rest

import net.bestia.account.Authority
import net.bestia.api.auth.WebClientAuthFilter.Companion.ACCOUNT_ID
import net.bestia.api.bugreport.BugReport
import net.bestia.api.bugreport.BugReportBanRepository
import net.bestia.api.bugreport.BugReportBanService
import net.bestia.api.bugreport.BugReportProperties
import net.bestia.api.bugreport.BugReportRepository
import net.bestia.api.bus.LoginClient
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.time.ZoneId

/**
 * The bug reports players sent, for GMs holding [Authority.BUG_REPORTS]. A report's files live in the issue it became,
 * so the detail links there instead of carrying them.
 */
@RestController
@RequestMapping("/v1/web-client/gm/bug-reports")
class GmBugReportController(
  private val login: LoginClient,
  private val reports: BugReportRepository,
  private val bans: BugReportBanRepository,
  private val banning: BugReportBanService,
  properties: BugReportProperties,
) {

  private val github = properties.github

  data class BugReportSummary(
    val id: Long,
    val kind: String,
    val status: String,
    val accountId: Long,
    val masterId: Long?,
    val clientVersion: String?,
    val preview: String,
    val createdAtEpochMs: Long,
  )

  data class BugReportPage(val reports: List<BugReportSummary>, val hasMore: Boolean)

  data class BugReportDetail(
    val id: Long,
    val kind: String,
    val status: String,
    val accountId: Long,
    val masterId: Long?,
    val clientVersion: String?,
    val signature: String?,
    val text: String,
    val issueUrl: String?,
    val senderBanned: Boolean,
    val createdAtEpochMs: Long,
  )

  /** Newest first. [page] counts from 0. */
  @GetMapping
  fun list(
    @RequestAttribute(ACCOUNT_ID) accountId: Long,
    @RequestParam(defaultValue = "0") page: Int,
  ): BugReportPage {
    login.require(accountId, Authority.BUG_REPORTS)

    val found = reports.findAllByOrderByIdDesc(PageRequest.of(page.coerceAtLeast(0), PAGE_SIZE + 1))

    return BugReportPage(found.take(PAGE_SIZE).map(::summaryOf), hasMore = found.size > PAGE_SIZE)
  }

  @GetMapping("/{reportId}")
  fun detail(@RequestAttribute(ACCOUNT_ID) accountId: Long, @PathVariable reportId: Long): BugReportDetail {
    login.require(accountId, Authority.BUG_REPORTS)

    return detailOf(reportOf(reportId))
  }

  /** The sender's later reports are answered as accepted and dropped. Their account itself is not touched. */
  @PostMapping("/{reportId}/ban-sender")
  fun banSender(@RequestAttribute(ACCOUNT_ID) accountId: Long, @PathVariable reportId: Long): BugReportDetail {
    login.require(accountId, Authority.BUG_REPORTS)

    val report = reportOf(reportId)
    banning.ban(report.accountId, "report $reportId, by GM $accountId")

    return detailOf(reportOf(reportId))
  }

  private fun reportOf(reportId: Long): BugReport {
    return reports.findById(reportId).orElseThrow { ResponseStatusException(HttpStatus.NOT_FOUND, "No report $reportId") }
  }

  private fun summaryOf(report: BugReport): BugReportSummary {
    return BugReportSummary(
      id = report.id,
      kind = report.kind.name,
      status = report.status.name,
      accountId = report.accountId,
      masterId = report.masterId,
      clientVersion = report.clientVersion,
      preview = report.text.orEmpty().take(PREVIEW_LENGTH),
      createdAtEpochMs = report.createdAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
    )
  }

  private fun detailOf(report: BugReport): BugReportDetail {
    val issue = report.issueNumber
    val issueUrl = if (issue != null && github.isConfigured) "${github.webUrl}/${github.repo}/issues/$issue" else null

    return BugReportDetail(
      id = report.id,
      kind = report.kind.name,
      status = report.status.name,
      accountId = report.accountId,
      masterId = report.masterId,
      clientVersion = report.clientVersion,
      signature = report.signature,
      text = report.text.orEmpty(),
      issueUrl = issueUrl,
      senderBanned = bans.existsById(report.accountId),
      createdAtEpochMs = report.createdAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
    )
  }

  private companion object {
    const val PAGE_SIZE = 25
    const val PREVIEW_LENGTH = 160
  }
}
