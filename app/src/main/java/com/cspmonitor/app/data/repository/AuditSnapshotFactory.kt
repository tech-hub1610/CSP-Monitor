package com.cspmonitor.app.data.repository

import com.cspmonitor.app.audit.AuditJson
import com.cspmonitor.app.audit.AuditOperatorSnapshot
import com.cspmonitor.app.audit.AuditRoles
import com.cspmonitor.app.data.db.CspOperatorEntity
import com.cspmonitor.app.data.db.CspPointEntity
import com.cspmonitor.app.data.db.CspWithOperators
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString

/** Immutable CSP/operator snapshot captured when an audit draft is created. */
data class AuditSnapshotBundle(
    val cspJson: String,
    val mainKoJson: String,
    val subKosJson: String,
    val operatorsJson: String,
    val operators: List<AuditOperatorSnapshot>
)

object AuditSnapshotFactory {

    fun build(source: CspWithOperators, now: Long = System.currentTimeMillis()): AuditSnapshotBundle {
        val csp = source.csp
        val active = source.operators.filter { it.isActive }
        val mainKo = active.firstOrNull { it.role == AuditRoles.MAIN_KO }
            ?: CspOperatorEntity(
                cspId = csp.cspId,
                role = AuditRoles.MAIN_KO,
                slotIndex = 0,
                operatorName = csp.cspName,
                contactNumber = csp.mainKoContact,
                isActive = true,
                assignedAt = now
            )
        val subKos = active
            .filter { it.role == AuditRoles.SUB_KO }
            .sortedBy { it.slotIndex }

        val operators = buildList {
            add(mainKo.toSnapshot())
            subKos.forEach { add(it.toSnapshot()) }
        }

        return AuditSnapshotBundle(
            cspJson = AuditJson.codec.encodeToString(CspPointEntity.serializer(), csp),
            mainKoJson = AuditJson.codec.encodeToString(CspOperatorEntity.serializer(), mainKo),
            subKosJson = AuditJson.codec.encodeToString(
                ListSerializer(CspOperatorEntity.serializer()),
                subKos
            ),
            operatorsJson = AuditJson.codec.encodeToString(
                ListSerializer(CspOperatorEntity.serializer()),
                source.operators
            ),
            operators = operators
        )
    }

    private fun CspOperatorEntity.toSnapshot(): AuditOperatorSnapshot = AuditOperatorSnapshot(
        sourceOperatorId = id.takeIf { it > 0 },
        role = role,
        slotIndex = slotIndex,
        operatorName = operatorName,
        contactNumber = contactNumber,
        isActive = isActive
    )
}
