package com.cspmonitor.app.security

enum class ServiceGroup(val label: String) {
    OPERATIONS("Operations"),
    DATA("Data"),
    PREFERENCES("Preferences")
}

enum class ServiceKey(
    val label: String,
    val description: String,
    val group: ServiceGroup,
    val defaultForSupervisor: Boolean
) {
    REPORTS(
        "Reports & quick entry",
        "Daily reports, quick queue and detailed entry",
        ServiceGroup.OPERATIONS,
        true
    ),
    FOLLOW_UPS(
        "Follow-ups",
        "Log, schedule and close follow-ups",
        ServiceGroup.OPERATIONS,
        true
    ),
    CSP_DIRECTORY(
        "CSP directory",
        "Browse CSPs, profiles and their reports",
        ServiceGroup.OPERATIONS,
        true
    ),
    CSP_AUDIT(
        "CSP audits",
        "Start, resume and submit CSP visit audits",
        ServiceGroup.OPERATIONS,
        true
    ),
    CSP_AUDIT_REPORTS(
        "CSP audit reports",
        "Download audit PDFs and view document expiry",
        ServiceGroup.DATA,
        false
    ),
    CSP_MANAGE(
        "Add & edit CSPs",
        "Create CSPs, operators and edit CSP details",
        ServiceGroup.OPERATIONS,
        false
    ),
    TARGETS(
        "Targets",
        "Create and assign daily or monthly targets",
        ServiceGroup.OPERATIONS,
        false
    ),
    HOURLY_MONITORING(
        "Hourly monitoring",
        "Cycles, slots, deadlines and compliance",
        ServiceGroup.OPERATIONS,
        false
    ),
    CSP_IMPORT(
        "Bulk CSP upload",
        "Import CSP lists from CSV",
        ServiceGroup.OPERATIONS,
        false
    ),

    REPORT_HISTORY(
        "Report history",
        "Audit trail and correction log",
        ServiceGroup.DATA,
        true
    ),
    EDIT_REPORTS(
        "Edit saved reports",
        "Modify or delete previously filed reports",
        ServiceGroup.DATA,
        false
    ),
    ANALYTICS(
        "Analytics",
        "Trends, compliance and rankings",
        ServiceGroup.DATA,
        true
    ),
    EXPORT(
        "Reports & export",
        "PDF, CSV and Excel exports",
        ServiceGroup.DATA,
        false
    ),
    SHARE_DAILY(
        "Share daily report",
        "Compose and share today's summary",
        ServiceGroup.DATA,
        true
    ),
    BACKUP(
        "Backup",
        "Create and share a data backup",
        ServiceGroup.DATA,
        false
    ),
    RESTORE(
        "Restore",
        "Validate and restore a backup file",
        ServiceGroup.DATA,
        false
    ),

    SETTINGS(
        "Settings & parameters",
        "Report parameters, cycles and account",
        ServiceGroup.PREFERENCES,
        false
    ),
    WHATSAPP_TEMPLATES(
        "WhatsApp templates",
        "Message templates and variables",
        ServiceGroup.PREFERENCES,
        false
    ),
    NOTIFICATIONS(
        "Notifications",
        "Reminders, alerts and sounds",
        ServiceGroup.PREFERENCES,
        false
    );

    companion object {
        val all: List<ServiceKey> = entries.toList()
        val supervisorDefaults: Set<ServiceKey> = entries.filter { it.defaultForSupervisor }.toSet()

        fun defaultsFor(role: AuthRole): Set<ServiceKey> =
            if (role == AuthRole.ADMIN) entries.toSet() else supervisorDefaults

        fun grouped(): List<Pair<ServiceGroup, List<ServiceKey>>> =
            ServiceGroup.entries.map { group -> group to entries.filter { it.group == group } }
    }
}
