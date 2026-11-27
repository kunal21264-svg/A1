package com.example.engine

import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ReplayFrameSummary(
    val id: Long,
    val timestamp: String,
    val packageName: String,
    val elementCount: Int,
    val keyTexts: String
)

data class ClipboardAlert(
    val snippet: String,
    val category: String,
    val capturedAt: String
)

/**
 * Memory-bounded Visual Replay Ring Buffer + Passive Clipboard Error Copilot.
 * Caps retained snapshots to 30 lightweight structured frames to protect 8 GB RAM during gaming.
 */
class VisualReplayBuffer(private val context: Context) {
    private val maxFrames = 30
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _frames = MutableStateFlow<List<ReplayFrameSummary>>(emptyList())
    val frames: StateFlow<List<ReplayFrameSummary>> = _frames.asStateFlow()

    private val _clipboardAlert = MutableStateFlow<ClipboardAlert?>(null)
    val clipboardAlert: StateFlow<ClipboardAlert?> = _clipboardAlert.asStateFlow()

    private var lastClipboardText = ""

    fun recordSnapshot(snapshot: ScreenSnapshot) {
        val topTexts = snapshot.nodes
            .map { it.bestLabel }
            .filter { it.length in 2..60 }
            .distinct()
            .take(8)
            .joinToString(" · ")

        val entry = ReplayFrameSummary(
            id = snapshot.capturedAtMs,
            timestamp = timeFmt.format(Date(snapshot.capturedAtMs)),
            packageName = snapshot.packageName.substringAfterLast('.'),
            elementCount = snapshot.nodes.size,
            keyTexts = topTexts.ifBlank { "Visual frame captured" }
        )

        val updated = (listOf(entry) + _frames.value).take(maxFrames)
        _frames.value = updated
    }

    fun buildReplayContextPrompt(): String {
        val list = _frames.value
        if (list.isEmpty()) return "No recent screen replay frames recorded yet."
        return list.take(12).joinToString("\n") { frame ->
            "[${frame.timestamp}] App=${frame.packageName} (${frame.elementCount} nodes): ${frame.keyTexts}"
        }
    }

    fun clearReplay() {
        _frames.value = emptyList()
    }

    fun scanClipboardForErrors(): ClipboardAlert? {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        val text = clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
        if (text.length < 12 || text == lastClipboardText) return _clipboardAlert.value
        lastClipboardText = text

        val lower = text.lowercase()
        val category = when {
            lower.contains("exception") || lower.contains("traceback") || lower.contains("at java.") ||
                lower.contains("fatal") || lower.contains("error:") -> "Error / Traceback"
            lower.contains("http 4") || lower.contains("http 5") || lower.contains("failed") -> "API / Network Fault"
            lower.startsWith("http://") || lower.startsWith("https://") -> "Copied URL"
            else -> return null
        }

        val alert = ClipboardAlert(
            snippet = text.take(400),
            category = category,
            capturedAt = timeFmt.format(Date())
        )
        _clipboardAlert.value = alert
        return alert
    }

    fun dismissClipboardAlert() {
        _clipboardAlert.value = null
    }
}
