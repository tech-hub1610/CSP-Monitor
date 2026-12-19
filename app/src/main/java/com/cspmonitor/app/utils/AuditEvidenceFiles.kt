package com.cspmonitor.app.utils

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * Evidence photos live in app-private storage so they are never exposed to
 * shared media directories. The FileProvider grant only exposes one file at a
 * time to the camera app that captured it.
 */
object AuditEvidenceFiles {

    fun newPhotoUri(context: Context, auditId: Long, tag: String): Pair<File, Uri> {
        val directory = File(context.filesDir, "audit_evidence/$auditId").apply { mkdirs() }
        val safeTag = tag.ifBlank { "evidence" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(directory, "${safeTag}_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return file to uri
    }

    fun deleteQuietly(file: File?) {
        runCatching { file?.takeIf { it.exists() }?.delete() }
    }

    fun evidenceDir(context: Context, auditId: Long): File =
        File(context.filesDir, "audit_evidence/$auditId")
}
