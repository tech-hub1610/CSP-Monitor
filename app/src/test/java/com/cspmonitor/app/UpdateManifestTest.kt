package com.cspmonitor.app

import com.cspmonitor.app.online.UpdateManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManifestTest {

    private val valid = """
        {
          "versionCode": 3,
          "versionName": "1.2.0",
          "apkUrl": "https://files.catbox.moe/example.apk",
          "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
          "sizeBytes": 18400000,
          "notes": ["In-app updates", "Animated sign-out"],
          "mandatory": false,
          "publishedAt": "2026-11-28"
        }
    """.trimIndent()

    @Test
    fun parsesRawManifest_andComparesVersions() {
        val manifest = UpdateManifest.parse(valid)
        assertNotNull(manifest)
        manifest!!
        assertEquals(3, manifest.versionCode)
        assertEquals("1.2.0", manifest.versionName)
        assertEquals(2, manifest.notes.size)
        assertEquals(listOf("https://files.catbox.moe/example.apk"), manifest.apkUrls)
        assertTrue(manifest.isNewerThan(2))
        assertFalse(manifest.isNewerThan(3))
        assertFalse(manifest.isNewerThan(4))
    }

    @Test
    fun parsesMirrorList_andDropsInsecureEntries() {
        val withMirrors = valid.replace(
            "\"apkUrl\": \"https://files.catbox.moe/example.apk\",",
            "\"apkUrl\": \"https://files.catbox.moe/example.apk\",\n" +
                "\"apkUrls\": [\"https://files.catbox.moe/example.apk\", \"http://insecure.example/app.apk\", \"https://filebin.net/bin/app.bin\"],"
        )
        val manifest = UpdateManifest.parse(withMirrors)
        assertNotNull(manifest)
        assertEquals(2, manifest!!.apkUrls.size)
        assertEquals("https://files.catbox.moe/example.apk", manifest.apkUrl)
        assertEquals("https://filebin.net/bin/app.bin", manifest.apkUrls.last())
    }

    @Test
    fun extractsManifestFromRenderedReleasePage() {
        val page = """
            <html><body>
            <article>
              <div><p>{<br>
                &quot;versionCode&quot;: 3,<br>
                &quot;versionName&quot;: &quot;1.2.0&quot;,<br>
                &quot;apkUrl&quot;: &quot;https://files.catbox.moe/example.apk&quot;,<br>
                &quot;sha256&quot;: &quot;0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef&quot;,<br>
                &quot;sizeBytes&quot;: 18400000,<br>
                &quot;notes&quot;: [&quot;In-app updates&quot;],<br>
                &quot;mandatory&quot;: true<br>
              }</p></div>
            </article>
            </body></html>
        """.trimIndent()

        val extracted = UpdateManifest.extractJson(page)
        assertNotNull(extracted)
        val manifest = UpdateManifest.parse(extracted!!)
        assertNotNull(manifest)
        assertEquals("1.2.0", manifest!!.versionName)
        assertEquals(1, manifest.notes.size)
        assertTrue(manifest.mandatory)
        assertTrue(manifest.isNewerThan(2))
    }

    @Test
    fun rejectsInsecureOrMalformedManifests() {
        assertNull(UpdateManifest.parse(valid.replace("https://", "http://")))
        assertNull(UpdateManifest.parse(valid.replace("\"versionCode\": 3", "\"versionCode\": 0")))
        assertNull(
            UpdateManifest.parse(
                valid.replace(
                    "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                    "not-a-checksum"
                )
            )
        )
        assertNull(UpdateManifest.parse("""{"versionCode": 3}"""))
    }

    @Test
    fun extractsManifest_whenAnUnrelatedArticleComesFirst() {
        // Mirrors rentry.co: an advert/warning article precedes the release note,
        // and later script blocks contain braces of their own.
        val page = """
            <html><body>
            <article class="warning"><p>Do not share passwords.</p></article>
            <article>
              <div><p>{<br>
                "versionCode": 7,<br>
                "versionName": "1.3.0",<br>
                "apkUrl": "<a href="https://filebin.net/csp/app.bin">https://filebin.net/csp/app.bin</a>",<br>
                "apkUrls": [<br>
                  "<a href="https://filebin.net/csp/app.bin">https://filebin.net/csp/app.bin</a>",<br>
                  "https://files.catbox.moe/mirror.apk"<br>
                ],<br>
                "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",<br>
                "sizeBytes": 17816510,<br>
                "notes": ["Audit sync", "Download progress"],<br>
                "mandatory": false<br>
              }</p></div>
            </article>
            <script src="/static/app.js?v=1"></script>
            <script>window.cfg = { "x": 1 };</script>
            </body></html>
        """.trimIndent()

        val extracted = UpdateManifest.extractJson(page)
        assertNotNull(extracted)
        val manifest = UpdateManifest.parse(extracted!!)
        assertNotNull(manifest)
        assertEquals(7, manifest!!.versionCode)
        assertEquals("1.3.0", manifest.versionName)
        assertEquals("https://filebin.net/csp/app.bin", manifest.apkUrl)
        assertTrue(manifest.apkUrls.contains("https://files.catbox.moe/mirror.apk"))
        assertFalse(manifest.mandatory)
    }
}
