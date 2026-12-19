package com.cspmonitor.app

import com.cspmonitor.app.utils.DownloadPhase
import com.cspmonitor.app.utils.DownloadProgress
import com.cspmonitor.app.utils.DownloadTracker
import com.cspmonitor.app.utils.ReportDownloads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadTrackerTest {

    @Test
    fun percentAndEtaReflectWrittenBytes() {
        val progress = DownloadProgress(
            fileName = "CSP-Audit_CSP-1_AUD-1.pdf",
            phase = DownloadPhase.SAVING,
            writtenBytes = 512,
            totalBytes = 1_024,
            startedAt = System.currentTimeMillis() - 1_000L,
            message = "Saving"
        )
        assertEquals(50, progress.percent)
        val eta = progress.etaSeconds
        assertNotNull(eta)
        assertTrue((eta ?: 0L) in 1..5)
        assertTrue(progress.sizeLabel().contains("/"))
        assertTrue(progress.etaLabel().contains("left"))
    }

    @Test
    fun formatBytesUsesKbAndMb() {
        assertEquals("0 KB", DownloadProgress.formatBytes(0))
        assertEquals("1 KB", DownloadProgress.formatBytes(1_024))
        assertTrue(DownloadProgress.formatBytes(2L * 1024 * 1024).contains("MB"))
    }

    @Test
    fun trackerPublishesAndClearsOneDownload() {
        DownloadTracker.start("report.pdf")
        val started = DownloadTracker.state.value
        assertEquals(DownloadPhase.PREPARING, started?.phase)
        assertTrue(started!!.fileName.endsWith(".pdf"))

        DownloadTracker.progress("report.pdf", 25, 100)
        assertEquals(25, DownloadTracker.state.value?.percent)

        DownloadTracker.success(
            fileName = "report.pdf",
            total = 100,
            location = "Downloads/report.pdf",
            fileUri = "content://downloads/1",
            mimeType = "application/pdf"
        )
        assertEquals(DownloadPhase.DONE, DownloadTracker.state.value?.phase)
        assertEquals(100, DownloadTracker.state.value?.percent)
        assertEquals("content://downloads/1", DownloadTracker.state.value?.fileUri)
        assertEquals("application/pdf", DownloadTracker.state.value?.mimeType)

        DownloadTracker.failure("broken.pdf", "disk full")
        assertEquals(DownloadPhase.FAILED, DownloadTracker.state.value?.phase)

        DownloadTracker.clear()
        assertNull(DownloadTracker.state.value)
    }

    @Test
    fun sanitizeFileNamePreservesRequestedExtension() {
        assertEquals("CSP_Param_Report.pdf", ReportDownloads.sanitizeFileName("CSP_Param_Report", "pdf"))
        assertEquals("CSP_Param_Report.xlsx", ReportDownloads.sanitizeFileName("CSP_Param_Report", "xlsx"))
        assertEquals("CSP_Param_Report.png", ReportDownloads.sanitizeFileName("CSP_Param_Report", "png"))
        assertEquals("already.xlsx", ReportDownloads.sanitizeFileName("already.xlsx", "xlsx"))
    }
}
