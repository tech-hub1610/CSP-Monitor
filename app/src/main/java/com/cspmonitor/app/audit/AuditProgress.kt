package com.cspmonitor.app.audit

object AuditProgress {

    fun requiredKeys(spec: AuditSectionSpec, operators: List<AuditOperatorRef>): List<String> {
        if (spec.code == AuditSectionCodes.SUB_KO) {
            return operators
                .filter { it.role == AuditRoles.SUB_KO }
                .flatMap { op ->
                    AuditSubKoFields.required.map { field ->
                        AuditSubKoFields.answerKey(op.slotIndex, field.key)
                    }
                }
        }
        if (spec.code == AuditSectionCodes.VISIT) {
            // The pre-audit gate records whether the CSP was open; count it as
            // a required answer so completion reflects the missing choice.
            return spec.fields.filter { it.required }.map { it.key } + "csp_opened"
        }
        return spec.fields.filter { it.required }.map { it.key }
    }

    fun evaluate(
        spec: AuditSectionSpec,
        state: AuditSectionState,
        operators: List<AuditOperatorRef>
    ): AuditSectionCompletion {
        val required = requiredKeys(spec, operators)
        if (required.isEmpty()) {
            val notApplicable = spec.code == AuditSectionCodes.SUB_KO &&
                operators.none { it.role == AuditRoles.SUB_KO }
            return AuditSectionCompletion(
                code = spec.code,
                title = spec.title,
                status = if (notApplicable) AuditSectionStatus.NOT_APPLICABLE else AuditSectionStatus.COMPLETE,
                answered = 0,
                required = 0,
                percent = 100
            )
        }
        val answered = required.count { !state.answers[it].isNullOrBlank() }
        val percent = answered * 100 / required.size
        val status = when {
            answered == 0 -> AuditSectionStatus.NOT_STARTED
            answered >= required.size -> AuditSectionStatus.COMPLETE
            else -> AuditSectionStatus.IN_PROGRESS
        }
        return AuditSectionCompletion(spec.code, spec.title, status, answered, required.size, percent)
    }

    fun evaluateAll(
        states: Map<String, AuditSectionState>,
        operators: List<AuditOperatorRef>
    ): List<AuditSectionCompletion> = AuditSchema.sections
        .sortedBy { it.sortOrder }
        .map { spec -> evaluate(spec, states[spec.code] ?: AuditSectionState(), operators) }

    fun overall(completions: List<AuditSectionCompletion>): Int {
        if (completions.isEmpty()) return 0
        return completions.sumOf { it.percent } / completions.size
    }
}
