package com.cspmonitor.app.utils

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.cspmonitor.app.data.repository.CspImportParser
import java.net.URLEncoder

object ContactIntents {

    fun hasCallPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Initiates direct phone call (ACTION_CALL) when CALL_PHONE permission is granted;
     * falls back cleanly to ACTION_DIAL if permission is denied/unavailable.
     */
    fun initiateDirectCall(context: Context, phoneNumber: String): Boolean {
        val clean = CspImportParser.normalizePhone(phoneNumber)
        if (clean.isBlank()) {
            Toast.makeText(context, "Phone number is unavailable", Toast.LENGTH_SHORT).show()
            return false
        }
        return try {
            val action = if (hasCallPermission(context)) Intent.ACTION_CALL else Intent.ACTION_DIAL
            val intent = Intent(action, Uri.parse("tel:$clean")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: SecurityException) {
            dialFallback(context, clean)
        } catch (_: Throwable) {
            Toast.makeText(context, "No phone app available", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun dialFallback(context: Context, clean: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun openWhatsAppChat(context: Context, phoneNumber: String, message: String): Boolean {
        val digits = CspImportParser.normalizePhone(phoneNumber)
        if (digits.isBlank()) {
            Toast.makeText(context, "Valid contact number required for WhatsApp", Toast.LENGTH_SHORT).show()
            return false
        }
        val intlNumber = if (digits.length == 10) "91$digits" else digits
        val encoded = URLEncoder.encode(message, "UTF-8")
        val uri = Uri.parse("https://wa.me/$intlNumber?text=$encoded")
        return try {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            Toast.makeText(context, "Could not open WhatsApp or browser", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun shareTextToWhatsAppOrChooser(context: Context, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pm = context.packageManager
        val waPackage = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }
        if (waPackage != null) {
            try {
                val waIntent = Intent(intent).setPackage(waPackage)
                context.startActivity(waIntent)
                return
            } catch (_: Throwable) {
                // fallback to chooser below
            }
        }
        try {
            val chooser = Intent.createChooser(intent, "Share Daily Report").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (_: Throwable) {
            Toast.makeText(context, "No sharing app found", Toast.LENGTH_SHORT).show()
        }
    }
}
