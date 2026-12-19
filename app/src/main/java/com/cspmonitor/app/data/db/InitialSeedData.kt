package com.cspmonitor.app.data.db

object InitialSeedData {

    fun defaultParameters(): List<ReportParameterEntity> = listOf(
        ReportParameterEntity("PMJJBY", "PMJJBY", "PMJJBY", 1, isEnabled = true, isSystemDefault = true, defaultTarget = 5),
        ReportParameterEntity("PMSBY", "PMSBY", "PMSBY", 2, isEnabled = true, isSystemDefault = true, defaultTarget = 10),
        ReportParameterEntity("APY", "APY", "APY", 3, isEnabled = true, isSystemDefault = true, defaultTarget = 3),
        ReportParameterEntity("JDY", "JDY", "JDY", 4, isEnabled = true, isSystemDefault = true, defaultTarget = 8),
        ReportParameterEntity("INOP_REKYC", "INOP. REKYC", "INOP. REKYC", 5, isEnabled = true, isSystemDefault = true, defaultTarget = 12),
        ReportParameterEntity("QR_REKYC", "QR REKYC", "QR REKYC", 6, isEnabled = true, isSystemDefault = true, defaultTarget = 8),
        ReportParameterEntity("INOP_REKYC_BR_SUBMIT", "INOP REKYC BR. SUBMIT", "INOP BR", 7, isEnabled = true, isSystemDefault = true, defaultTarget = 4),
        ReportParameterEntity("WHATSAPP_BANKING", "WHATSAPP BANKING", "WA BNK", 8, isEnabled = true, isSystemDefault = true, defaultTarget = 10)
    )

    fun defaultCycles(): List<ReportCycleEntity> = listOf(
        ReportCycleEntity("cycle_morning", "11:00 AM", "11:00", isFinal = false, isMandatory = false, isEnabled = true, sortOrder = 1),
        ReportCycleEntity("cycle_12pm", "12:00 PM", "12:00", isFinal = false, isMandatory = true, isEnabled = true, sortOrder = 2),
        ReportCycleEntity("cycle_2pm", "02:00 PM", "14:00", isFinal = false, isMandatory = true, isEnabled = true, sortOrder = 3),
        ReportCycleEntity("cycle_4pm", "04:00 PM", "16:00", isFinal = false, isMandatory = true, isEnabled = true, sortOrder = 4),
        ReportCycleEntity("cycle_final", "06:30 PM Final", "18:30", isFinal = true, isMandatory = true, isEnabled = true, sortOrder = 5)
    )

    fun defaultQuickRemarks(): List<FollowUpQuickRemarkEntity> = listOf(
        "Report Awaited",
        "Target Reminder Given",
        "CSP Not Reachable",
        "CSP Busy",
        "Will Submit Shortly",
        "Report Received After Follow-up",
        "Target Achieved",
        "Target Pending",
        "Training/Guidance Provided",
        "Data Correction Required",
        "Re-KYC Reminder Given",
        "QR Re-KYC Reminder Given",
        "INOP Reminder Given",
        "Other"
    ).mapIndexed { index, label ->
        FollowUpQuickRemarkEntity(label = label, isEnabled = true, sortOrder = index + 1)
    }

    fun defaultWhatsAppTemplates(): List<WhatsAppTemplateEntity> = listOf(
        WhatsAppTemplateEntity(
            name = "Daily Report Reminder",
            category = "Reporting",
            body = "Namaste {CSP Name} ({CSP ID}), please submit your daily CSP business report for {Date} before {Reporting Deadline}.",
            isEnabled = true,
            isDefault = true
        ),
        WhatsAppTemplateEntity(
            name = "Pending Report Reminder",
            category = "Reporting",
            body = "Reminder: {CSP Name} ({CSP ID}), your report for {Date} is still pending. Kindly send your figures at the earliest.",
            isEnabled = true,
            isDefault = true
        ),
        WhatsAppTemplateEntity(
            name = "Target Reminder",
            category = "Targets",
            body = "Hi {CSP Name} ({CSP ID}), for {Date}, your remaining pending target for {Parameter} is {Pending Target}. Please prioritize completion today.",
            isEnabled = true,
            isDefault = true
        ),
        WhatsAppTemplateEntity(
            name = "Re-KYC Reminder",
            category = "Compliance",
            body = "Dear {CSP Name} ({CSP ID}), kindly focus on INOP. REKYC completions today ({Date}). Remaining target: {Pending Target}.",
            isEnabled = true,
            isDefault = true
        ),
        WhatsAppTemplateEntity(
            name = "QR Re-KYC Reminder",
            category = "Compliance",
            body = "Dear {CSP Name} ({CSP ID}), please prioritize QR Re-KYC submissions for {Date} before {Reporting Deadline}.",
            isEnabled = true,
            isDefault = true
        ),
        WhatsAppTemplateEntity(
            name = "General Message",
            category = "General",
            body = "Hello {CSP Name} ({CSP ID}), contacting you regarding CSP operations on {Date}.",
            isEnabled = true,
            isDefault = true
        ),
        WhatsAppTemplateEntity(
            name = "Custom Template",
            category = "Custom",
            body = "Hi {CSP Name} ({CSP ID}), please update status for {Parameter} by {Reporting Deadline}.",
            isEnabled = true,
            isDefault = false
        )
    )
}
