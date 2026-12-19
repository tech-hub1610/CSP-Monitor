package com.cspmonitor.app.data.repository

import com.cspmonitor.app.data.db.CspOperatorEntity
import com.cspmonitor.app.data.db.CspPointEntity
import com.cspmonitor.app.data.db.FollowUpEntity
import com.cspmonitor.app.data.db.DailyReportEntity
import com.cspmonitor.app.data.db.DailyReportValueEntity
import com.cspmonitor.app.data.db.ReportCycleEntity
import com.cspmonitor.app.data.db.ReportParameterEntity
import com.cspmonitor.app.data.db.TargetValueEntity
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class CspDailyReportStatus {
    SUBMITTED,
    PARTIAL,
    LATE,
    ZERO_REPORT,
    NOT_REPORTED,
    DRAFT,
    PENDING,
    INACTIVE
}

enum class TargetStatus {
    ACHIEVED,
    IN_PROGRESS,
    NOT_ACHIEVED,
    NO_TARGET
}

data class ParameterAggregate(
    val parameter: ReportParameterEntity,
    val achieved: Int,
    val target: Int
) {
    val remaining: Int get() = (target - achieved).coerceAtLeast(0)
    val achievementPercent: Float
        get() = if (target > 0) ((achieved.toFloat() / target.toFloat()) * 100f) else 0f
}

data class CspDaySummary(
    val csp: CspPointEntity,
    val operators: List<CspOperatorEntity>,
    val reportStatus: CspDailyReportStatus,
    val targetStatus: TargetStatus,
    val parameterValues: Map<String, Int>,
    val targetValues: Map<String, Int>,
    val totalAchieved: Int,
    val totalTarget: Int,
    val reportsOnDate: List<DailyReportEntity>,
    val hasPendingFollowUp: Boolean
) {
    val achievementPercent: Float
        get() = if (totalTarget > 0) (totalAchieved.toFloat() / totalTarget.toFloat()) * 100f else 0f
}

object ReportCalculator {

    val ISO_DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun todayIso(): String = LocalDate.now().format(ISO_DATE)

    /**
     * Computes a CSP's effective parameter achievement for a single date,
     * respecting CUMULATIVE (latest submitted cycle snapshot) vs INCREMENTAL (sum of all submitted cycles).
     * Draft reports are excluded from official achievement totals.
     */
    fun computeCspDayAchievements(
        reportsForCspOnDate: List<Pair<DailyReportEntity, List<DailyReportValueEntity>>>,
        cyclesById: Map<String, ReportCycleEntity>,
        reportingMode: String
    ): Map<String, Int> {
        val officialReports = reportsForCspOnDate.filter { (r, _) -> r.status != "DRAFT" }
        if (officialReports.isEmpty()) return emptyMap()

        return if (reportingMode.equals("INCREMENTAL", ignoreCase = true)) {
            val sums = linkedMapOf<String, Int>()
            for ((_, values) in officialReports) {
                for (v in values) {
                    sums[v.parameterCode] = (sums[v.parameterCode] ?: 0) + v.value
                }
            }
            sums
        } else {
            // CUMULATIVE: use the latest cycle by cycle sortOrder, breaking ties by submittedAt/updatedAt
            val latest = officialReports.maxWithOrNull(
                compareBy<Pair<DailyReportEntity, List<DailyReportValueEntity>>>(
                    { cyclesById[it.first.cycleId]?.sortOrder ?: Int.MAX_VALUE },
                    { it.first.submittedAt ?: it.first.updatedAt }
                )
            )
            latest?.second?.associate { it.parameterCode to it.value } ?: emptyMap()
        }
    }

    fun determineCspDayStatus(
        csp: CspPointEntity,
        reportsOnDate: List<DailyReportEntity>
    ): CspDailyReportStatus {
        if (!csp.isActive) return CspDailyReportStatus.INACTIVE
        if (reportsOnDate.isEmpty()) return CspDailyReportStatus.PENDING

        val official = reportsOnDate.filter { it.status != "DRAFT" }
        if (official.isEmpty()) return CspDailyReportStatus.DRAFT

        // Latest official report determines day status, while preserving partial/late/not-reported flags
        val latest = official.maxByOrNull { it.submittedAt ?: it.updatedAt }!!
        return when {
            latest.status == "NOT_REPORTED" -> CspDailyReportStatus.NOT_REPORTED
            latest.isLate -> CspDailyReportStatus.LATE
            latest.isPartial -> CspDailyReportStatus.PARTIAL
            latest.isZeroReport || latest.status == "ZERO_REPORT" -> CspDailyReportStatus.ZERO_REPORT
            else -> CspDailyReportStatus.SUBMITTED
        }
    }

    fun determineTargetStatus(
        totalAchieved: Int,
        totalTarget: Int,
        hasTarget: Boolean
    ): TargetStatus {
        if (!hasTarget || totalTarget <= 0) return TargetStatus.NO_TARGET
        return when {
            totalAchieved >= totalTarget -> TargetStatus.ACHIEVED
            totalAchieved > 0 -> TargetStatus.IN_PROGRESS
            else -> TargetStatus.NOT_ACHIEVED
        }
    }

    fun computeTargetStatusFromMaps(
        achieved: Map<String, Int>,
        targets: Map<String, Int>,
        enabledParameterCodes: Set<String>
    ): TargetStatus {
        val relevantTargets = targets.filterKeys { it in enabledParameterCodes }
        val totalTarget = relevantTargets.values.sum()
        if (totalTarget <= 0) return TargetStatus.NO_TARGET
        val totalAchieved = enabledParameterCodes.sumOf { achieved[it] ?: 0 }
        return determineTargetStatus(totalAchieved, totalTarget, hasTarget = true)
    }

    fun isSubmissionLate(
        submittedTimeHHmm: String,
        deadlineHHmm: String
    ): Boolean {
        val subMins = parseHHmmToMinutes(submittedTimeHHmm) ?: return false
        val dueMins = parseHHmmToMinutes(deadlineHHmm) ?: return false
        return subMins > dueMins
    }

    fun parseHHmmToMinutes(hhmm: String): Int? {
        val parts = hhmm.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun formatPercent(pct: Float): String {
        return "${pct.roundToInt()}%"
    }

    fun substituteWhatsAppVariables(
        templateBody: String,
        cspName: String,
        cspId: String,
        dateDisplay: String,
        deadline: String,
        pendingTarget: String,
        parameterName: String
    ): String {
        return templateBody
            .replace("{CSP Name}", cspName, ignoreCase = true)
            .replace("{CSP ID}", cspId, ignoreCase = true)
            .replace("{Date}", dateDisplay, ignoreCase = true)
            .replace("{Reporting Deadline}", formatTime12Hr(deadline), ignoreCase = true)
            .replace("{Pending Target}", pendingTarget, ignoreCase = true)
            .replace("{Parameter}", parameterName, ignoreCase = true)
    }

    fun safeParseDate(isoDate: String): LocalDate {
        return runCatching { LocalDate.parse(isoDate.trim()) }.getOrElse { LocalDate.now() }
    }

    fun formatTime12Hr(hhmm: String): String {
        val mins = parseHHmmToMinutes(hhmm) ?: return hhmm
        val h24 = mins / 60
        val m = mins % 60
        val amPm = if (h24 < 12) "AM" else "PM"
        val h12 = when {
            h24 == 0 -> 12
            h24 > 12 -> h24 - 12
            else -> h24
        }
        return String.format(Locale.US, "%02d:%02d %s", h12, m, amPm)
    }

    fun nowTime12Hr(): String {
        return LocalTime.now().format(DateTimeFormatter.ofPattern("hh:mm a", Locale.US))
    }

    fun formatTimestamp12Hr(millis: Long, pattern: String = "dd MMM yyyy, hh:mm a"): String {
        return SimpleDateFormat(pattern, Locale.US).format(Date(millis))
    }

    fun formatDateTime12Hr(dateTimeStr: String): String {
        val parts = dateTimeStr.trim().split(" ")
        if (parts.size != 2) return dateTimeStr
        val d = runCatching { LocalDate.parse(parts[0]).format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.US)) }
            .getOrElse { parts[0] }
        val t = formatTime12Hr(parts[1])
        return "$d, $t"
    }

    private val BUSINESS_FIGURE_LABELS = listOf(
        "INOP_REKYC" to "Inoperative ReKYC/ReKYC :",
        "QR_REKYC" to "QR Code ReKYC :",
        "PMJJBY" to "PMJJBY :",
        "PMSBY" to "PMSBY :",
        "JDY" to "PMJDY :",
        "APY" to "APY :",
        "INOP_REKYC_BR_SUBMIT" to "Inoperative Branch Submit :",
        "WHATSAPP_BANKING" to "Whatsapp Banking :"
    )

    fun formatDatedDdMmYyyy(isoDate: String): String {
        return runCatching {
            LocalDate.parse(isoDate.trim()).format(DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.US))
        }.getOrElse { isoDate }
    }

    fun formatBusinessCount(value: Int): String {
        return if (value in 1..9) "0$value" else value.toString()
    }

    fun shortCspIdSuffix(cspId: String): String {
        val digits = cspId.filter { it.isDigit() }
        val source = if (digits.isNotEmpty()) digits else cspId.trim()
        val tail = source.takeLast(3)
        return tail.trimStart('0').ifEmpty { "0" }
    }

    fun buildDailyTextReport(
        template: String,
        dateDisplay: String,
        timeDisplay: String,
        receivedCount: Int,
        pendingCount: Int,
        paramAggregates: List<ParameterAggregate>,
        cspSummaries: List<CspDaySummary>,
        enabledParams: List<ReportParameterEntity>,
        followUps: List<FollowUpEntity> = emptyList()
    ): String {
        val aggByCode = paramAggregates.associateBy { it.parameter.code }
        val orderedLines = mutableListOf<String>()
        val handledCodes = mutableSetOf<String>()

        for ((code, prefix) in BUSINESS_FIGURE_LABELS) {
            val agg = aggByCode[code] ?: continue
            handledCodes.add(code)
            orderedLines.add(
                if (agg.achieved > 0) "$prefix ${formatBusinessCount(agg.achieved)}" else prefix
            )
        }
        paramAggregates.filter { it.parameter.code !in handledCodes }.forEach { agg ->
            orderedLines.add(
                if (agg.achieved > 0) "${agg.parameter.displayName} : ${formatBusinessCount(agg.achieved)}"
                else "${agg.parameter.displayName} :"
            )
        }
        val paramTotalsText = orderedLines.joinToString("\n")

        val activeSummaries = cspSummaries.filter { it.csp.isActive }
        val cspListText = activeSummaries.joinToString("\n") { s ->
            val breakdown = enabledParams.mapNotNull { p ->
                val v = s.parameterValues[p.code] ?: 0
                if (v > 0) "${p.shortName}:$v" else null
            }.joinToString(", ")
            val statusStr = when (s.reportStatus) {
                CspDailyReportStatus.PENDING, CspDailyReportStatus.DRAFT -> "PENDING"
                CspDailyReportStatus.NOT_REPORTED -> "NOT REPORTED"
                else -> "Tot:${s.totalAchieved}" + if (breakdown.isNotBlank()) " ($breakdown)" else ""
            }
            "• ${s.csp.cspId} ${s.csp.cspName}: $statusStr"
        }
        val pendingList = activeSummaries
            .filter {
                it.reportStatus == CspDailyReportStatus.PENDING ||
                    it.reportStatus == CspDailyReportStatus.DRAFT ||
                    it.reportStatus == CspDailyReportStatus.NOT_REPORTED
            }
            .joinToString("\n") { "• ${it.csp.cspId} ${it.csp.cspName}" }
            .ifBlank { "None (All Received)" }

        val pendingZeroItems = activeSummaries.filter { s ->
            s.reportStatus == CspDailyReportStatus.NOT_REPORTED ||
                s.reportStatus == CspDailyReportStatus.PENDING ||
                s.reportStatus == CspDailyReportStatus.DRAFT ||
                s.reportStatus == CspDailyReportStatus.ZERO_REPORT ||
                s.totalAchieved == 0
        }
        val followUpsByCsp = followUps.groupBy { it.cspId }
        val notReportedBlock = if (pendingZeroItems.isEmpty()) {
            ""
        } else {
            buildString {
                appendLine("Not Reported (${formatBusinessCount(pendingZeroItems.size)})")
                appendLine("ID")
                appendLine(
                    pendingZeroItems.joinToString("\n") { s ->
                        val reportRemark = s.reportsOnDate
                            .sortedByDescending { it.submittedAt ?: it.updatedAt }
                            .firstOrNull { it.remarks.isNotBlank() }
                            ?.remarks
                            .orEmpty()
                        val followUpRemark = followUpsByCsp[s.csp.cspId]
                            .orEmpty()
                            .maxByOrNull { "${it.followUpDate} ${it.followUpTime}" }
                            ?.let { f -> f.quickRemark.ifBlank { f.detailedRemark } }
                            .orEmpty()
                        val remarkText = reportRemark
                            .ifBlank { followUpRemark }
                            .replace(Regex("\\s+"), " ")
                            .trim()
                            .ifBlank { "Zero Figure" }
                        "${shortCspIdSuffix(s.csp.cspId).padStart(3)} - $remarkText"
                    }
                )
            }
        }

        val grandTotal = paramAggregates.sumOf { it.achieved }

        var rendered = template
            .replace("{Date}", dateDisplay, ignoreCase = true)
            .replace("{Time}", timeDisplay, ignoreCase = true)
            .replace("{Received}", receivedCount.toString(), ignoreCase = true)
            .replace("{Pending}", pendingCount.toString(), ignoreCase = true)
            .replace("{Total}", grandTotal.toString(), ignoreCase = true)
            .replace("{PARAM_TOTALS}", paramTotalsText, ignoreCase = true)
            .replace("{CSP_LIST}", cspListText, ignoreCase = true)
            .replace("{PENDING_LIST}", pendingList, ignoreCase = true)

        rendered = if (rendered.contains("{NOT_REPORTED}", ignoreCase = true)) {
            rendered.replace("{NOT_REPORTED}", notReportedBlock, ignoreCase = true)
        } else if (notReportedBlock.isNotBlank()) {
            "${rendered.trimEnd()}\n\n$notReportedBlock"
        } else {
            rendered
        }
        return rendered.trimEnd('\n', '\r')
    }
}
