package com.cspmonitor.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Lightweight projection used on CSP cards to show the last submitted audit. */
data class CspLastAudit(
    val cspId: String,
    val auditDate: String,
    val submittedAt: Long?
)

@Dao
interface AuditDao {

    @Query(
        "SELECT cspId, MAX(auditDate) AS auditDate, MAX(submittedAt) AS submittedAt " +
            "FROM audits WHERE status != 'DRAFT' GROUP BY cspId"
    )
    fun observeLastAuditPerCsp(): Flow<List<CspLastAudit>>

    @Query("SELECT * FROM audits ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AuditEntity>>

    @Query("SELECT * FROM audits WHERE status = :status ORDER BY updatedAt DESC")
    fun observeByStatus(status: String): Flow<List<AuditEntity>>

    @Query("SELECT * FROM audits WHERE cspId = :cspId ORDER BY auditDate DESC, createdAt DESC")
    fun observeForCsp(cspId: String): Flow<List<AuditEntity>>

    @Query("SELECT * FROM audits WHERE id = :id")
    fun observeById(id: Long): Flow<AuditEntity?>

    @Query("SELECT * FROM audits WHERE id = :id")
    suspend fun getById(id: Long): AuditEntity?

    @Query("SELECT * FROM audits WHERE auditCode = :code LIMIT 1")
    suspend fun getByCode(code: String): AuditEntity?

    @Query("SELECT * FROM audit_sections WHERE auditId = :auditId AND sectionCode = :code LIMIT 1")
    suspend fun findSection(auditId: Long, code: String): AuditSectionEntity?

    @Query("SELECT * FROM audit_operators WHERE auditId = :auditId AND role = :role AND slotIndex = :slot LIMIT 1")
    suspend fun findOperator(auditId: Long, role: String, slot: Int): AuditOperatorEntity?

    @Query("SELECT * FROM audit_revisions WHERE auditId = :auditId AND revisionNumber = :number LIMIT 1")
    suspend fun findRevision(auditId: Long, number: Int): AuditRevisionEntity?

    @Query("SELECT * FROM audit_evidence WHERE remoteId = :remoteId LIMIT 1")
    suspend fun findEvidenceByRemoteId(remoteId: String): AuditEvidenceEntity?

    @Query("SELECT * FROM audit_findings WHERE auditId = :auditId AND findingCode = :code LIMIT 1")
    suspend fun findFinding(auditId: Long, code: String): AuditFindingEntity?

    @Query("SELECT * FROM audit_finding_actions WHERE remoteId = :remoteId LIMIT 1")
    suspend fun findActionByRemoteId(remoteId: String): AuditFindingActionEntity?

    @Query("UPDATE audit_evidence SET remoteId = :remoteId WHERE id = :id")
    suspend fun setEvidenceRemoteId(id: Long, remoteId: String)

    @Query("UPDATE audit_finding_actions SET remoteId = :remoteId WHERE id = :id")
    suspend fun setActionRemoteId(id: Long, remoteId: String)

    @Query("SELECT * FROM audits WHERE cspId = :cspId AND status = :status ORDER BY updatedAt DESC LIMIT 1")
    suspend fun findLatestForCspByStatus(cspId: String, status: String): AuditEntity?

    @Transaction
    @Query("SELECT * FROM audits WHERE id = :id")
    suspend fun getDetails(id: Long): AuditWithDetails?

    @Transaction
    @Query("SELECT * FROM audits WHERE id = :id")
    fun observeDetails(id: Long): Flow<AuditWithDetails?>

    @Transaction
    @Query("SELECT * FROM audits WHERE status != 'DRAFT' ORDER BY submittedAt DESC, auditDate DESC")
    fun observeFinishedDetails(): Flow<List<AuditWithDetails>>

    @Transaction
    @Query("SELECT * FROM audits WHERE cspId = :cspId AND status != 'DRAFT' ORDER BY auditDate DESC, createdAt DESC LIMIT 1")
    suspend fun getLatestFinishedDetailsForCsp(cspId: String): AuditWithDetails?

    @Query("SELECT * FROM audit_sections WHERE auditId = :auditId ORDER BY sortOrder")
    suspend fun getSections(auditId: Long): List<AuditSectionEntity>

    @Query("SELECT * FROM audit_sections WHERE auditId = :auditId ORDER BY sortOrder")
    fun observeSections(auditId: Long): Flow<List<AuditSectionEntity>>

    @Query("SELECT * FROM audit_sections WHERE auditId = :auditId AND sectionCode = :sectionCode LIMIT 1")
    suspend fun getSection(auditId: Long, sectionCode: String): AuditSectionEntity?

    @Query("SELECT * FROM audit_evidence WHERE auditId = :auditId ORDER BY capturedAt DESC")
    suspend fun getEvidence(auditId: Long): List<AuditEvidenceEntity>

    @Query("SELECT * FROM audit_evidence WHERE id = :evidenceId LIMIT 1")
    suspend fun getEvidenceById(evidenceId: Long): AuditEvidenceEntity?

    @Query("SELECT * FROM audit_evidence WHERE auditId = :auditId ORDER BY capturedAt DESC")
    fun observeEvidence(auditId: Long): Flow<List<AuditEvidenceEntity>>

    @Query("SELECT * FROM audit_operators WHERE auditId = :auditId ORDER BY role, slotIndex")
    suspend fun getOperators(auditId: Long): List<AuditOperatorEntity>

    @Query("SELECT * FROM audit_operators WHERE auditId = :auditId ORDER BY role, slotIndex")
    fun observeOperators(auditId: Long): Flow<List<AuditOperatorEntity>>

    @Query("SELECT * FROM audit_revisions WHERE auditId = :auditId ORDER BY revisionNumber DESC")
    suspend fun getRevisions(auditId: Long): List<AuditRevisionEntity>

    @Insert
    suspend fun insertAudit(audit: AuditEntity): Long

    @Update
    suspend fun updateAudit(audit: AuditEntity): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSections(sections: List<AuditSectionEntity>)

    @Update
    suspend fun updateSection(section: AuditSectionEntity): Int

    @Insert
    suspend fun insertEvidence(evidence: AuditEvidenceEntity): Long

    @Query("DELETE FROM audit_evidence WHERE id = :evidenceId")
    suspend fun deleteEvidence(evidenceId: Long): Int

    @Insert
    suspend fun insertOperators(operators: List<AuditOperatorEntity>)

    @Update
    suspend fun updateOperator(operator: AuditOperatorEntity): Int

    @Insert
    suspend fun insertRevision(revision: AuditRevisionEntity): Long

    @Query("DELETE FROM audits WHERE id = :auditId")
    suspend fun deleteAuditById(auditId: Long): Int

    // Backup / restore support -------------------------------------------------

    @Query("SELECT * FROM audits")
    suspend fun getAllAudits(): List<AuditEntity>

    @Query("SELECT * FROM audit_sections")
    suspend fun getAllSections(): List<AuditSectionEntity>

    @Query("SELECT * FROM audit_findings ORDER BY openedAt DESC")
    fun observeAllFindings(): Flow<List<AuditFindingEntity>>

    @Query("SELECT * FROM audit_findings WHERE auditId = :auditId ORDER BY openedAt DESC")
    fun observeFindingsForAudit(auditId: Long): Flow<List<AuditFindingEntity>>

    @Query("SELECT * FROM audit_findings WHERE cspId = :cspId ORDER BY openedAt DESC")
    fun observeFindingsForCsp(cspId: String): Flow<List<AuditFindingEntity>>

    @Query("SELECT * FROM audit_finding_actions ORDER BY createdAt ASC")
    fun observeAllFindingActions(): Flow<List<AuditFindingActionEntity>>

    @Query("SELECT * FROM audit_finding_actions WHERE findingId = :findingId ORDER BY createdAt ASC")
    fun observeActionsForFinding(findingId: Long): Flow<List<AuditFindingActionEntity>>

    @Query("SELECT * FROM audit_findings WHERE id = :id")
    suspend fun getFinding(id: Long): AuditFindingEntity?

    @Insert
    suspend fun insertFinding(finding: AuditFindingEntity): Long

    @Update
    suspend fun updateFinding(finding: AuditFindingEntity)

    @Query("DELETE FROM audit_findings WHERE id = :id")
    suspend fun deleteFindingById(id: Long)

    @Insert
    suspend fun insertFindingAction(action: AuditFindingActionEntity): Long

    @Query("SELECT * FROM audit_findings")
    suspend fun getAllFindings(): List<AuditFindingEntity>

    @Query("SELECT * FROM audit_finding_actions")
    suspend fun getAllFindingActions(): List<AuditFindingActionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllFindings(findings: List<AuditFindingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllFindingActions(actions: List<AuditFindingActionEntity>)

    @Query("DELETE FROM audit_finding_actions")
    suspend fun clearFindingActions()

    @Query("DELETE FROM audit_findings")
    suspend fun clearFindings()

    @Query("SELECT * FROM audit_evidence")
    suspend fun getAllEvidence(): List<AuditEvidenceEntity>

    @Query("SELECT * FROM audit_operators")
    suspend fun getAllOperators(): List<AuditOperatorEntity>

    @Query("SELECT * FROM audit_revisions")
    suspend fun getAllRevisions(): List<AuditRevisionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllAudits(audits: List<AuditEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllSections(sections: List<AuditSectionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllEvidence(evidence: List<AuditEvidenceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllOperators(operators: List<AuditOperatorEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllRevisions(revisions: List<AuditRevisionEntity>)

    @Query("DELETE FROM audit_revisions")
    suspend fun clearRevisions()

    @Query("DELETE FROM audit_evidence")
    suspend fun clearEvidence()

    @Query("DELETE FROM audit_operators")
    suspend fun clearOperators()

    @Query("DELETE FROM audit_sections")
    suspend fun clearSections()

    @Query("DELETE FROM audits")
    suspend fun clearAudits()
}
