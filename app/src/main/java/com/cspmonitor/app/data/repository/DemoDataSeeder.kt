package com.cspmonitor.app.data.repository

import androidx.room.withTransaction
import com.cspmonitor.app.data.db.ActivityLogEntity
import com.cspmonitor.app.data.db.BranchEntity
import com.cspmonitor.app.data.db.CspMonitorDatabase
import com.cspmonitor.app.data.db.CspOperatorEntity
import com.cspmonitor.app.data.db.CspPointEntity
import com.cspmonitor.app.data.db.CspTargetEntity
import com.cspmonitor.app.data.db.DailyReportEntity
import com.cspmonitor.app.data.db.DailyReportValueEntity
import com.cspmonitor.app.data.db.FollowUpEntity
import com.cspmonitor.app.data.db.OperatorAssignmentEntity
import com.cspmonitor.app.data.db.TargetValueEntity

object DemoDataSeeder {

    suspend fun loadDemoNetwork(db: CspMonitorDatabase) {
        val today = ReportCalculator.todayIso()
        val now = System.currentTimeMillis()
        db.withTransaction {
            val branches = listOf(
                BranchEntity(branchCode = "BR001", branchName = "Lucknow Main Branch", region = "Central"),
                BranchEntity(branchCode = "BR002", branchName = "Barabanki Chowk", region = "East"),
                BranchEntity(branchCode = "BR003", branchName = "Sitapur Highway", region = "North")
            )
            branches.forEach { b ->
                if (db.branchDao().findByCode(b.branchCode) == null) {
                    db.branchDao().upsert(b)
                }
            }
            val branchMap = db.branchDao().getAll().associateBy { it.branchCode }

            data class SeedCsp(
                val id: String,
                val name: String,
                val phone: String,
                val branchCode: String,
                val subKos: List<Pair<String, String>>,
                val active: Boolean = true
            )

            val seeds = listOf(
                SeedCsp("CSP1001", "Rajesh Kumar", "9876543210", "BR001", listOf("Aman Verma" to "9876500011", "Priya Singh" to "9876500012")),
                SeedCsp("CSP1002", "Sunita Devi", "9876543211", "BR001", emptyList()),
                SeedCsp("CSP1003", "Mahesh Sharma", "9876543212", "BR002", listOf("Rohit Yadav" to "9876500021")),
                SeedCsp(
                    "CSP1004", "Anil Tiwari", "9876543213", "BR002",
                    listOf(
                        "Karan Tiwari" to "9876500031",
                        "Neha Gupta" to "9876500032",
                        "Deepak Mishra" to "9876500033",
                        "Sonal Rai" to "9876500034",
                        "Vivek Patel" to "9876500035"
                    )
                ),
                SeedCsp("CSP1005", "Kavita Mishra", "9876543214", "BR003", listOf("Suresh Pal" to "9876500041")),
                SeedCsp("CSP1006", "Dinesh Chauhan", "9876543215", "BR003", emptyList()),
                SeedCsp("CSP1007", "Pankaj Srivastava", "9876543216", "BR001", listOf("Ritu Saxena" to "9876500051")),
                SeedCsp("CSP1008", "Harish Chandra", "9876543217", "BR002", emptyList(), active = false)
            )

            seeds.forEach { s ->
                if (db.cspDao().getById(s.id) == null) {
                    val br = branchMap[s.branchCode]
                    db.cspDao().insert(
                        CspPointEntity(
                            cspId = s.id,
                            cspName = s.name,
                            mainKoContact = s.phone,
                            branchId = br?.id ?: 0,
                            branchName = br?.branchName ?: s.branchCode,
                            branchCode = s.branchCode,
                            subKoAssigned = s.subKos.isNotEmpty(),
                            isActive = s.active,
                            remarks = if (s.active) "Sample demo CSP point" else "Temporarily inactive demo CSP",
                            isDemo = true,
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                    val ops = mutableListOf(
                        CspOperatorEntity(
                            cspId = s.id,
                            role = "MAIN_KO",
                            slotIndex = 0,
                            operatorName = s.name,
                            contactNumber = s.phone,
                            isActive = s.active,
                            assignedAt = now
                        )
                    )
                    s.subKos.forEachIndexed { idx, (sn, sp) ->
                        ops.add(
                            CspOperatorEntity(
                                cspId = s.id,
                                role = "SUB_KO",
                                slotIndex = idx + 1,
                                operatorName = sn,
                                contactNumber = sp,
                                isActive = s.active,
                                assignedAt = now
                            )
                        )
                    }
                    db.cspDao().insertOperators(ops)
                    ops.forEach { op ->
                        db.cspDao().insertAssignmentHistory(
                            OperatorAssignmentEntity(
                                cspId = s.id,
                                operatorName = op.operatorName,
                                contactNumber = op.contactNumber,
                                role = op.role,
                                slotIndex = op.slotIndex,
                                action = "ASSIGNED",
                                effectiveFrom = now,
                                remarks = "Demo network seed"
                            )
                        )
                    }
                }
            }

            // Targets for today
            val params = db.reportParameterDao().getEnabled()
            seeds.filter { it.active }.forEach { s ->
                if (db.targetDao().findTarget(s.id, today, "DAILY") == null) {
                    val tId = db.targetDao().insertTarget(
                        CspTargetEntity(
                            cspId = s.id,
                            targetDate = today,
                            periodType = "DAILY",
                            assignmentType = "ALL",
                            remarks = "Daily baseline target",
                            assignedBy = "Demo Seed"
                        )
                    )
                    db.targetDao().insertValues(
                        params.map { p -> TargetValueEntity(tId, p.code, p.defaultTarget) }
                    )
                }
            }

            // Reports for today: CSP1001 cumulative (12PM + 4PM), CSP1002 submitted, CSP1003 partial, CSP1004 late, CSP1005-1007 pending
            if (db.dailyReportDao().findByCspDateCycle("CSP1001", today, "cycle_12pm") == null) {
                val r1 = db.dailyReportDao().insertReport(
                    DailyReportEntity(
                        cspId = "CSP1001",
                        reportDate = today,
                        cycleId = "cycle_12pm",
                        cycleLabel = "12:00 PM",
                        reportingMode = "CUMULATIVE",
                        status = "SUBMITTED",
                        attributedOperatorName = "Rajesh Kumar",
                        attributedRole = "MAIN_KO",
                        enteredBy = "Supervisor",
                        remarks = "Midday cumulative update",
                        submittedAt = now - 7_200_000L
                    )
                )
                db.dailyReportDao().insertValues(
                    listOf(
                        DailyReportValueEntity(r1, "PMJJBY", 3),
                        DailyReportValueEntity(r1, "PMSBY", 5),
                        DailyReportValueEntity(r1, "APY", 1),
                        DailyReportValueEntity(r1, "JDY", 4),
                        DailyReportValueEntity(r1, "INOP_REKYC", 7),
                        DailyReportValueEntity(r1, "QR_REKYC", 3),
                        DailyReportValueEntity(r1, "INOP_REKYC_BR_SUBMIT", 1),
                        DailyReportValueEntity(r1, "WHATSAPP_BANKING", 4)
                    )
                )
            }
            if (db.dailyReportDao().findByCspDateCycle("CSP1001", today, "cycle_4pm") == null) {
                val r2 = db.dailyReportDao().insertReport(
                    DailyReportEntity(
                        cspId = "CSP1001",
                        reportDate = today,
                        cycleId = "cycle_4pm",
                        cycleLabel = "04:00 PM",
                        reportingMode = "CUMULATIVE",
                        status = "SUBMITTED",
                        attributedOperatorName = "Aman Verma",
                        attributedRole = "SUB_KO",
                        enteredBy = "Supervisor",
                        remarks = "Afternoon cumulative progress",
                        submittedAt = now - 1_800_000L
                    )
                )
                db.dailyReportDao().insertValues(
                    listOf(
                        DailyReportValueEntity(r2, "PMJJBY", 6),
                        DailyReportValueEntity(r2, "PMSBY", 11),
                        DailyReportValueEntity(r2, "APY", 3),
                        DailyReportValueEntity(r2, "JDY", 8),
                        DailyReportValueEntity(r2, "INOP_REKYC", 18),
                        DailyReportValueEntity(r2, "QR_REKYC", 9),
                        DailyReportValueEntity(r2, "INOP_REKYC_BR_SUBMIT", 4),
                        DailyReportValueEntity(r2, "WHATSAPP_BANKING", 10)
                    )
                )
            }
            if (db.dailyReportDao().findByCspDateCycle("CSP1002", today, "cycle_4pm") == null) {
                val r3 = db.dailyReportDao().insertReport(
                    DailyReportEntity(
                        cspId = "CSP1002",
                        reportDate = today,
                        cycleId = "cycle_4pm",
                        cycleLabel = "04:00 PM",
                        reportingMode = "CUMULATIVE",
                        status = "SUBMITTED",
                        attributedOperatorName = "Sunita Devi",
                        attributedRole = "MAIN_KO",
                        enteredBy = "Supervisor",
                        submittedAt = now - 1_200_000L
                    )
                )
                db.dailyReportDao().insertValues(
                    listOf(
                        DailyReportValueEntity(r3, "PMJJBY", 4),
                        DailyReportValueEntity(r3, "PMSBY", 8),
                        DailyReportValueEntity(r3, "APY", 2),
                        DailyReportValueEntity(r3, "JDY", 6),
                        DailyReportValueEntity(r3, "INOP_REKYC", 12),
                        DailyReportValueEntity(r3, "QR_REKYC", 6),
                        DailyReportValueEntity(r3, "INOP_REKYC_BR_SUBMIT", 2),
                        DailyReportValueEntity(r3, "WHATSAPP_BANKING", 7)
                    )
                )
            }
            if (db.dailyReportDao().findByCspDateCycle("CSP1003", today, "cycle_2pm") == null) {
                val r4 = db.dailyReportDao().insertReport(
                    DailyReportEntity(
                        cspId = "CSP1003",
                        reportDate = today,
                        cycleId = "cycle_2pm",
                        cycleLabel = "02:00 PM",
                        reportingMode = "CUMULATIVE",
                        status = "PARTIAL",
                        isPartial = true,
                        attributedOperatorName = "Mahesh Sharma",
                        attributedRole = "MAIN_KO",
                        enteredBy = "Supervisor",
                        remarks = "Awaiting evening INOP. Re-KYC batch",
                        submittedAt = now - 3_600_000L
                    )
                )
                db.dailyReportDao().insertValues(
                    listOf(
                        DailyReportValueEntity(r4, "PMJJBY", 2),
                        DailyReportValueEntity(r4, "PMSBY", 4),
                        DailyReportValueEntity(r4, "INOP_REKYC", 3)
                    )
                )
            }
            if (db.dailyReportDao().findByCspDateCycle("CSP1004", today, "cycle_final") == null) {
                val r5 = db.dailyReportDao().insertReport(
                    DailyReportEntity(
                        cspId = "CSP1004",
                        reportDate = today,
                        cycleId = "cycle_final",
                        cycleLabel = "06:30 PM Final",
                        reportingMode = "CUMULATIVE",
                        status = "LATE",
                        isLate = true,
                        attributedOperatorName = "Karan Tiwari",
                        attributedRole = "SUB_KO",
                        enteredBy = "Supervisor",
                        remarks = "Submitted after branch clearance",
                        submittedAt = now - 600_000L
                    )
                )
                db.dailyReportDao().insertValues(
                    listOf(
                        DailyReportValueEntity(r5, "PMJJBY", 5),
                        DailyReportValueEntity(r5, "PMSBY", 9),
                        DailyReportValueEntity(r5, "APY", 4),
                        DailyReportValueEntity(r5, "JDY", 7),
                        DailyReportValueEntity(r5, "INOP_REKYC", 14),
                        DailyReportValueEntity(r5, "QR_REKYC", 7),
                        DailyReportValueEntity(r5, "INOP_REKYC_BR_SUBMIT", 3),
                        DailyReportValueEntity(r5, "WHATSAPP_BANKING", 9)
                    )
                )
            }

            // Sample Follow-ups
            if (db.followUpDao().getAll().isEmpty()) {
                db.followUpDao().insertAll(
                    listOf(
                        FollowUpEntity(
                            cspId = "CSP1005",
                            contactPersonName = "Kavita Mishra",
                            contactRole = "MAIN_KO",
                            contactNumber = "9876543214",
                            contactMethod = "PHONE",
                            followUpDate = today,
                            followUpTime = "15:10",
                            quickRemark = "Will Submit Shortly",
                            detailedRemark = "Network outage at kiosk; promised submission by 5:30 PM.",
                            status = "PENDING",
                            nextFollowUpDateTime = "$today 17:30"
                        ),
                        FollowUpEntity(
                            cspId = "CSP1006",
                            contactPersonName = "Dinesh Chauhan",
                            contactRole = "MAIN_KO",
                            contactNumber = "9876543215",
                            contactMethod = "WHATSAPP",
                            followUpDate = today,
                            followUpTime = "14:00",
                            quickRemark = "Re-KYC Reminder Given",
                            detailedRemark = "Sent WhatsApp reminder for QR Re-KYC & INOP submission.",
                            status = "FOLLOW_UP_LATER",
                            nextFollowUpDateTime = "$today 18:00"
                        ),
                        FollowUpEntity(
                            cspId = "CSP1007",
                            contactPersonName = "Ritu Saxena",
                            contactRole = "SUB_KO",
                            contactNumber = "9876500051",
                            contactMethod = "PHONE",
                            followUpDate = today,
                            followUpTime = "12:30",
                            quickRemark = "CSP Not Reachable",
                            detailedRemark = "Phone switched off during noon slot check.",
                            status = "NOT_REACHABLE",
                            nextFollowUpDateTime = "$today 16:30"
                        )
                    )
                )
            }

            val currentSettings = db.settingsAndCommsDao().getAppSettings() ?: com.cspmonitor.app.data.db.AppSettingsEntity()
            db.settingsAndCommsDao().upsertAppSettings(currentSettings.copy(demoDataLoaded = true))
            db.settingsAndCommsDao().insertLog(
                ActivityLogEntity(
                    category = "SYSTEM",
                    title = "Demo Network Loaded",
                    details = "Loaded 8 sample CSPs with targets, reports, and follow-ups (removable anytime)."
                )
            )
        }
    }

    suspend fun clearDemoNetwork(db: CspMonitorDatabase) {
        db.withTransaction {
            db.cspDao().deleteDemoCsps()
            val currentSettings = db.settingsAndCommsDao().getAppSettings() ?: com.cspmonitor.app.data.db.AppSettingsEntity()
            db.settingsAndCommsDao().upsertAppSettings(currentSettings.copy(demoDataLoaded = false))
            db.settingsAndCommsDao().insertLog(
                ActivityLogEntity(
                    category = "SYSTEM",
                    title = "Demo Network Removed",
                    details = "All sample demo CSPs and associated demo records were removed."
                )
            )
        }
    }
}
