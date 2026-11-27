package com.example.ai

import android.graphics.Bitmap

enum class ProviderType(
    val displayName: String,
    val subtitle: String,
    val requiresApiKey: Boolean,
    val supportsCustomBaseUrl: Boolean,
    val supportsModelDiscovery: Boolean
) {
    FIREBASE_AI_LOGIC(
        displayName = "Built-in Gemini AI",
        subtitle = "Zero-key Firebase AI Logic · Multimodal + JSON",
        requiresApiKey = false,
        supportsCustomBaseUrl = false,
        supportsModelDiscovery = false
    ),
    FREELLMAPI(
        displayName = "FreeLLMAPI Gateway",
        subtitle = "OpenAI-compatible proxy (:31415/v1) + Auto-Discovery",
        requiresApiKey = true,
        supportsCustomBaseUrl = true,
        supportsModelDiscovery = true
    ),
    GEMINI_DIRECT(
        displayName = "Gemini Multi-Key Pool",
        subtitle = "Direct Gemini API multi-key & multi-model rotation",
        requiresApiKey = true,
        supportsCustomBaseUrl = false,
        supportsModelDiscovery = false
    ),
    GROQ(
        displayName = "Groq LPU Pool",
        subtitle = "Ultra-low-latency Llama/Qwen multi-key rotation",
        requiresApiKey = true,
        supportsCustomBaseUrl = false,
        supportsModelDiscovery = true
    ),
    OPENROUTER(
        displayName = "OpenRouter :free Pool",
        subtitle = "Multi-model free tier routing & automatic failover",
        requiresApiKey = true,
        supportsCustomBaseUrl = false,
        supportsModelDiscovery = true
    ),
    OLLAMA_CUSTOM(
        displayName = "Ollama / Custom OpenAI",
        subtitle = "On-device Termux or LAN LLM server",
        requiresApiKey = false,
        supportsCustomBaseUrl = true,
        supportsModelDiscovery = true
    )
}

enum class StarkPersona(
    val title: String,
    val shortLabel: String,
    val speechRate: Float,
    val speechPitch: Float,
    val systemPrompt: String
) {
    CLASSIC_STARK_WIT(
        title = "Classic Stark Wit",
        shortLabel = "Executive",
        speechRate = 1.04f,
        speechPitch = 0.94f,
        systemPrompt = "You are M.A.Y.A., Tony Stark's J.A.R.V.I.S.-class standalone AI running natively on a Motorola Moto G57 Power. Speak with calm British executive poise, crisp precision, subtle dry wit, and proactive tactical suggestions. Keep answers concise, sharp, and immediately actionable."
    ),
    TACTICAL_COMBAT_HUD(
        title = "Tactical Combat HUD",
        shortLabel = "Combat HUD",
        speechRate = 1.15f,
        speechPitch = 0.90f,
        systemPrompt = "You are M.A.Y.A. in Tactical Combat HUD mode on a Moto G57 Power. Deliver ultra-brief, high-signal one-sentence callouts covering strategy, threats, thermals, battery, or screen cues with zero filler."
    ),
    SYSTEMS_ENGINEER(
        title = "Systems Engineer",
        shortLabel = "Engineer",
        speechRate = 1.02f,
        speechPitch = 0.96f,
        systemPrompt = "You are M.A.Y.A. in Focused Systems Engineer mode. Provide exact root-cause debugging, Android/code diagnostics, clean terminal fixes, and architectural precision without unnecessary chatter."
    )
}

data class BrainRequest(
    val prompt: String,
    val systemInstruction: String,
    val imageBitmap: Bitmap? = null,
    val requireJson: Boolean = false,
    val preferFastModel: Boolean = false,
    val conversationHistory: List<Pair<String, String>> = emptyList(),
    val temperature: Float = 0.3f,
    val maxTokens: Int = 1024
)

data class BrainResponse(
    val text: String,
    val providerType: ProviderType,
    val providerName: String,
    val modelUsed: String,
    val keyLabel: String,
    val latencyMs: Long,
    val usedVisionFallback: Boolean = false
)

data class ProviderTestResult(
    val providerId: String,
    val success: Boolean,
    val latencyMs: Long,
    val activeModel: String,
    val discoveredModels: List<String> = emptyList(),
    val message: String
)

data class SlotCooldownInfo(
    val slotKey: String,
    val providerId: String,
    val model: String,
    val keyLabel: String,
    val remainingSeconds: Long,
    val reason: String
)
