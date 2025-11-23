package signalbot.bot

import kotlinx.serialization.Serializable

/**
 * Configuration for the AI Agent.
 * Separates configuration from logic.
 */
@Serializable
data class AIAgentConfig(
    val apiKey: String,
    val model: String = "openai/gpt-oss-120b", // Groq Llama 3.3 70B
    val temperature: Double = 0.7,
    val systemPrompt: String = "You are a helpful assistant connected to Signal."
)
