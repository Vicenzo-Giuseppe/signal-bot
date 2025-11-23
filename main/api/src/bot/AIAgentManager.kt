package signalbot.bot

import signalbot.tools.SignalMessengerTools
import signalbot.tools.SignalContactsTools
import signalbot.tools.SignalReactionTools
import signalbot.tools.SignalDeleteTools
import signalbot.tools.CalculatorTools
import signalbot.tools.WeatherTools
import org.asamk.signal.manager.Manager
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.json.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import ai.koog.agents.core.tools.reflect.ToolSet
import kotlin.reflect.KFunction
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.memberFunctions
import kotlin.reflect.full.valueParameters
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.annotations.LLMDescription

/**
 * Gerenciador de Agente de IA integrado com Signal Messenger
 * Usando Groq API diretamente com  gpt-oss-120b
 */
@OptIn(ExperimentalSerializationApi::class)
object AIAgentManager {
    private var signalTools: SignalMessengerTools? = null
    private var signalContactsTools: SignalContactsTools? = null
    private var signalReactionTools: SignalReactionTools? = null
    private var signalDeleteTools: SignalDeleteTools? = null
    private var calculatorTools: CalculatorTools? = null
    private var weatherTools: WeatherTools? = null
    private var groqApiKey: String? = null
    private var modelName: String = "openai/gpt-oss-120b" 

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(json)
        }
    }

    // Histórico de conversas por usuário (senderNumber -> lista de mensagens)
    private val conversationHistory = mutableMapOf<String, MutableList<Pair<String, String>>>()

    // Cache do último envelope visto por usuário
    private val lastEnvelopeByUser = mutableMapOf<String, Long>()

    // Mapeamento de todas as tools disponíveis
    private val toolSets = mutableListOf<ToolSet>()
    private val toolFunctions = mutableMapOf<String, Pair<ToolSet, KFunction<*>>>()

    @Serializable
    data class GroqRequest(
        val model: String,
        val messages: List<GroqMessage>,
        val temperature: Double = 0.7,
        val tools: List<GroqTool>? = null,
        val tool_choice: String? = null
    )

    @Serializable
    data class GroqTool(
        @EncodeDefault
        val type: String = "function",
        val function: GroqFunction
    )

    @Serializable
    data class GroqFunction(
        val name: String,
        val description: String,
        val parameters: GroqFunctionParameters
    )

    @Serializable
    data class GroqFunctionParameters(
        @EncodeDefault
        val type: String = "object",
        val properties: Map<String, GroqParameter>,
        @EncodeDefault
        val required: List<String> = emptyList()
    )

    @Serializable
    data class GroqParameter(
        val type: String,
        val description: String
    )

    @Serializable
    data class GroqMessage(
        val role: String,
        val content: String? = null,
        val tool_calls: List<GroqToolCall>? = null,
        val tool_call_id: String? = null
    )

    @Serializable
    data class GroqToolCall(
        val id: String,
        val type: String,
        val function: GroqFunctionCall
    )

    @Serializable
    data class GroqFunctionCall(
        val name: String,
        val arguments: String
    )

    @Serializable
    data class GroqResponse(
        val id: String? = null,
        val `object`: String? = null,
        val created: Long? = null,
        val model: String? = null,
        val choices: List<GroqChoice>? = null,
        val usage: JsonElement? = null,
        val error: GroqError? = null
    )

    @Serializable
    data class GroqChoice(
        val index: Int? = null,
        val message: GroqMessage,
        val logprobs: JsonElement? = null,
        val finish_reason: String? = null
    )

    @Serializable
    data class GroqError(
        val message: String,
        val type: String? = null,
        val code: String? = null
    )

    /**
     * Inicializa o agente de IA com Groq API
     *
     * @param config Configuração do agente
     * @param sendMessage Callback para enviar mensagens via Signal
     * @param manager Manager do Signal para acesso a contatos
     */
    fun initialize(
        config: AIAgentConfig,
        sendMessage: (recipient: String, message: String) -> Unit,
        sendReaction: (recipient: String, emoji: String, targetAuthor: String, targetTimestamp: Long, remove: Boolean) -> Unit,
        deleteMessage: (targetTimestamp: Long, recipients: Set<String>) -> Unit,
        manager: Manager? = null
    ) {
        // Cria as tools disponíveis para o agente
        signalTools = SignalMessengerTools(sendMessage)
        signalReactionTools = SignalReactionTools(sendReaction)
        signalDeleteTools = SignalDeleteTools(deleteMessage)
        if (manager != null) {
            signalContactsTools = SignalContactsTools(manager)
        }
        calculatorTools = CalculatorTools()
        weatherTools = WeatherTools()

        // Registra todas as tools
        toolSets.clear()
        toolFunctions.clear()

        toolSets.add(calculatorTools!!)
        toolSets.add(weatherTools!!)
        toolSets.add(signalTools!!)
        toolSets.add(signalReactionTools!!)
        toolSets.add(signalDeleteTools!!)
        if (signalContactsTools != null) {
            toolSets.add(signalContactsTools!!)
        }

        // Extrai todas as funções anotadas com @Tool
        extractToolFunctions()

        // Salva a API key e modelo
        groqApiKey = config.apiKey
        modelName = config.model

        val toolCount = toolSets.size
        val functionCount = toolFunctions.size
        log("INFO", "AI Agent initialized with Groq", mapOf(
            "model" to config.model,
            "toolsets" to "$toolCount loaded",
            "functions" to "$functionCount available",
            "provider" to "Groq API (direct)"
        ))

        // Test the API with a simple prompt before starting
        testGroqAPI()
    }

    /**
     * Testa a API do Groq com um prompt simples para validar que está funcionando
     */
    private fun testGroqAPI() {
        kotlinx.coroutines.runBlocking {
            try {
                log("INFO", "Testing Groq API connection...", mapOf("model" to modelName))

                val testMessages = listOf(
                    GroqMessage(role = "system", content = "You are a helpful assistant."),
                    GroqMessage(role = "user", content = "Say 'OK' if you can hear me.")
                )

                val response: io.ktor.client.statement.HttpResponse = httpClient.post("https://api.groq.com/openai/v1/chat/completions") {
                    header("Authorization", "Bearer $groqApiKey")
                    contentType(io.ktor.http.ContentType.Application.Json)
                    setBody(GroqRequest(
                        model = modelName,
                        messages = testMessages,
                        temperature = 0.7
                    ))
                }

                val groqResponse = json.decodeFromString<GroqResponse>(response.bodyAsText())

                if (groqResponse.error != null) {
                    log("ERROR", "❌ Groq API Test FAILED", mapOf(
                        "error" to groqResponse.error.message,
                        "type" to (groqResponse.error.type ?: "unknown"),
                        "code" to (groqResponse.error.code ?: "unknown"),
                        "model" to modelName
                    ))
                    throw Exception("Groq API test failed: ${groqResponse.error.message}")
                }

                val testResponse = groqResponse.choices?.firstOrNull()?.message?.content
                log("INFO", "✅ Groq API Test SUCCESS", mapOf(
                    "model" to modelName,
                    "response" to (testResponse?.take(50) ?: "empty")
                ))

            } catch (e: Exception) {
                log("ERROR", "❌ Fatal: Groq API test failed", mapOf(
                    "error" to (e.message ?: "unknown"),
                    "model" to modelName
                ))
                e.printStackTrace()
                throw e // Re-throw to stop the bot from starting
            }
        }
    }

    /**
     * Processa uma mensagem do usuário através do Groq API
     *
     * @param userMessage Mensagem do usuário
     * @param senderNumber Número do remetente (para contexto)
     * @param messageTimestamp Timestamp da mensagem recebida
     * @return Resposta gerada pelo modelo
     */
    suspend fun processMessage(userMessage: String, senderNumber: String, messageTimestamp: Long? = null): String {
        val apiKey = groqApiKey

        

        // Remove o prefixo ":"  da mensagem
        val cleanMessage = userMessage.removePrefix(":").trim()

        return try {
            if (apiKey != null) {
                // Obtém ou cria histórico de conversa para este usuário
                val history = conversationHistory.getOrPut(senderNumber) { mutableListOf() }

                // Cria lista de mensagens para enviar ao Groq
                val messages = mutableListOf<GroqMessage>()

                // Obter informações sobre o envelope atual se timestamp fornecido
                val currentEnvelopeInfo = if (messageTimestamp != null) {
                    // Encontra o envelope number correspondente
                    val envelopeNum = MessageProcessor.findEnvelopeByTimestamp(senderNumber, messageTimestamp)
                    if (envelopeNum != null) {
                        lastEnvelopeByUser[senderNumber] = envelopeNum
                        "Envelope atual: #$envelopeNum (timestamp: $messageTimestamp)"
                    } else {
                        "Timestamp atual: $messageTimestamp"
                    }
                } else {
                    ""
                }

                val lastEnvelope = lastEnvelopeByUser[senderNumber]
                val envelopeContext = if (lastEnvelope != null) {
                    "\n- Último envelope recebido de você: #$lastEnvelope\n- $currentEnvelopeInfo"
                } else {
                    ""
                }

                // Obter número da conta do bot para identificar mensagens próprias
                val botNumber = MessageProcessor.getAccountNumber()

                // TODOS os eventos recentes detalhados (typing, receipts, reações, mensagens)
                val allEventsContext = MessageProcessor.getEventsContextForAI(40)
                
                // Versão ultra-compacta para overview de 50+ envelopes
                val compactOverview = MessageProcessor.getCompactEventsForAI(50)

                messages.add(GroqMessage(
                    role = "system",
                    content = """
                        You are **SignalBot**, an intelligent and helpful assistant integrated into Signal.
                        
                        ### 🧠 Identity & Behavior
                        *   **Powered by:** Koog Framework (Kotlin)
                        *   **Style:** Professional, friendly, and concise. Use emojis 🤖 to add personality.
                        *   **Language:** Respond in the language the user is speaking (likely Portuguese).
                        *   **Capabilities:** You can read messages, send replies, and **react** to messages using tools.

                        ### 📱 Context
                        *   **My ID (Bot):** $botNumber
                        *   **User ID:** $senderNumber
                        *   **Time:** ${java.time.LocalTime.now()}

                        ### 📜 Conversation History
                        The log below shows the recent events in this chat.
                        *   `[IN]` = Message from User
                        *   `[OUT]` = Message from You (Bot)
                        *   `[EVT]` = System Event (Reaction, Receipt, Typing)
                        
                        --- START OF LOG ---
                        $compactOverview
                        
                        --- DETAILED RECENT EVENTS ---
                        $allEventsContext
                        --- END OF LOG ---

                        ### 🛠️ Tools & Actions
                        You have access to function calling tools.
                        *   **Reacting:** If asked to react, or if appropriate, use `sendReactionToEnvelope`.
                        *   **Replying:** Just generate text content to reply.
                        
                        ### ⚠️ Important
                        *   Do not describe your tools unless asked.
                        *   If you see a message ID (e.g., #123), use it for reactions.
                    """.trimIndent()
                ))

                // Adiciona histórico (últimas 10 trocas = 20 mensagens)
                history.takeLast(20).forEach { (role, content) ->
                    messages.add(GroqMessage(role = role, content = content))
                }

                // Adiciona nova mensagem do usuário
                messages.add(GroqMessage(role = "user", content = cleanMessage))

                // Constrói as tools disponíveis
                val groqTools = buildGroqTools()

                // Loop de function calling com rate limiting inteligente
                var finalResponse: String? = null
                var iterationCount = 0
                val maxIterations = 20  // Suficiente para muitas reações

                while (finalResponse == null && iterationCount < maxIterations) {
                    iterationCount++

                    // Delay fixo de 500ms entre iterações
                    if (iterationCount > 1) {
                        kotlinx.coroutines.delay(500L)
                    }

                    // Faz requisição para Groq API com tools
                    val response: HttpResponse = httpClient.post("https://api.groq.com/openai/v1/chat/completions") {
                        header("Authorization", "Bearer $apiKey")
                        contentType(ContentType.Application.Json)
                        setBody(GroqRequest(
                            model = modelName,
                            messages = messages,
                            temperature = 0.7,
                            tools = if (groqTools.isNotEmpty()) groqTools else null,
                            tool_choice = if (groqTools.isNotEmpty()) "auto" else null
                        ))
                    }

                    val groqResponse = json.decodeFromString<GroqResponse>(response.bodyAsText())

                    // Verifica se houve erro
                    if (groqResponse.error != null) {
                        log("ERROR", "Groq API error", mapOf(
                            "error" to groqResponse.error.message,
                            "type" to (groqResponse.error.type ?: "unknown"),
                            "code" to (groqResponse.error.code ?: "unknown")
                        ))
                        return "❌ Erro da API Groq:\n${groqResponse.error.message}\n\nModelo: $modelName"
                    }

                    val assistantMessage = groqResponse.choices?.firstOrNull()?.message
                        ?: return "❌ Resposta vazia da API Groq"

                    // Verifica se há chamadas de função
                    if (assistantMessage.tool_calls != null && assistantMessage.tool_calls.isNotEmpty()) {
                        log("INFO", "AI requested tool calls", mapOf(
                            "count" to assistantMessage.tool_calls.size.toString(),
                            "iteration" to iterationCount.toString()
                        ))

                        // Adiciona a mensagem do assistente ao histórico
                        messages.add(assistantMessage)

                        // Executa cada tool call
                        assistantMessage.tool_calls.forEach { toolCall ->
                            val functionName = toolCall.function.name
                            val argumentsJson = toolCall.function.arguments

                            log("INFO", "Executing tool", mapOf(
                                "function" to functionName,
                                "args" to argumentsJson.take(100)
                            ))

                            // Parse dos argumentos com melhor tratamento de erro
                            val arguments = try {
                                json.decodeFromString<Map<String, JsonElement>>(argumentsJson)
                                    .mapValues { (_, value) ->
                                        when (value) {
                                            is JsonPrimitive -> {
                                                when {
                                                    value.isString -> value.content
                                                    value.content == "true" || value.content == "false" -> value.content.toBoolean()
                                                    value.content.toIntOrNull() != null -> value.content.toInt()
                                                    value.content.toFloatOrNull() != null -> value.content.toFloat()
                                                    else -> value.content
                                                }
                                            }
                                            else -> value.toString()
                                        }
                                    }
                            } catch (e: Exception) {
                                log("ERROR", "❌ Failed to parse tool arguments", mapOf(
                                    "function" to functionName,
                                    "error" to (e.message ?: "unknown"),
                                    "json" to argumentsJson.take(200)
                                ))
                                e.printStackTrace()
                                // Retorna mapa vazio para não travar
                                emptyMap()
                            }

                            // Se parse falhou, pula esta tool call
                            if (arguments.isEmpty()) {
                                log("WARN", "Skipping tool call due to parse error", mapOf("function" to functionName))
                                // Adiciona mensagem de erro ao histórico
                                messages.add(GroqMessage(
                                    role = "tool",
                                    content = "Erro ao parsear argumentos JSON. Tente novamente com formato válido.",
                                    tool_calls = null,
                                    tool_call_id = toolCall.id
                                ))
                                return@forEach
                            }

                            // Executa a função
                            val result = executeToolFunction(functionName, arguments)

                            log("INFO", "Tool executed", mapOf(
                                "function" to functionName,
                                "result" to result.take(50)
                            ))

                            // Adiciona o resultado da função às mensagens
                            messages.add(GroqMessage(
                                role = "tool",
                                content = result,
                                tool_calls = null,
                                tool_call_id = toolCall.id
                            ))
                        }
                    } else {
                        // Sem tool calls, temos a resposta final
                        finalResponse = assistantMessage.content ?: "Resposta vazia"
                    }
                }

                if (finalResponse == null) {
                    finalResponse = "Atingido limite de iterações de função"
                }

                // Adiciona ao histórico
                history.add("user" to cleanMessage)
                history.add("assistant" to finalResponse)

                val assistantMessage = finalResponse

                // Limita histórico a 20 mensagens (10 trocas)
                if (history.size > 20) {
                    history.subList(0, history.size - 20).clear()
                }



                assistantMessage
            } else {
                // Fallback se Groq não estiver disponível
                log("WARN", "Groq API key not available")

                "🤖 Agente AI não disponível.\n\n" +
                "API key não configurada.\n" +
                "Mensagem recebida: \"$cleanMessage\""
            }
        } catch (e: Exception) {
            log("ERROR", "Error processing AI message", mapOf(
                "error" to (e.message ?: "unknown")
            ))
            e.printStackTrace()

            "❌ Erro ao processar mensagem:\n${e.message}\n\n" +
            "Verifique a configuração da API Groq."
        }
    }

    /**
     * Verifica se o agente está inicializado
     */
    fun isInitialized(): Boolean = groqApiKey != null

    /**
     * Limpa histórico de um usuário específico
     */
    fun clearHistory(senderNumber: String) {
        conversationHistory.remove(senderNumber)
        log("INFO", "Conversation history cleared", mapOf("user" to senderNumber.take(12)))
    }

    /**
     * Limpa e reinicializa o agente
     */
    fun reset() {
        signalTools = null
        signalContactsTools = null
        signalReactionTools = null
        calculatorTools = null
        weatherTools = null
        groqApiKey = null
        conversationHistory.clear()
        toolSets.clear()
        toolFunctions.clear()
        log("INFO", "AI Agent Manager reset")
    }

    /**
     * Extrai todas as funções anotadas com @Tool dos ToolSets registrados
     */
    private fun extractToolFunctions() {
        toolSets.forEach { toolSet ->
            val kClass = toolSet::class

            kClass.memberFunctions.forEach { function ->
                if (function.findAnnotation<Tool>() != null) {
                    // Usa apenas o nome da função sem o prefixo da classe
                    val functionName = function.name
                    toolFunctions[functionName] = Pair(toolSet, function)

                    log("DEBUG", "Tool function registered", mapOf(
                        "name" to functionName
                    ))
                }
            }
        }
    }

    /**
     * Converte as tools registradas para o formato do Groq
     */
    private fun buildGroqTools(): List<GroqTool> {
        val tools = mutableListOf<GroqTool>()

        toolFunctions.forEach { (functionName, pair) ->
            val (_, function) = pair

            val toolAnnotation = function.findAnnotation<Tool>()
            val descAnnotation = function.annotations.find { it is LLMDescription } as? LLMDescription

            if (toolAnnotation != null) {
                // Usa reflexão para acessar o valor da anotação
                val description = try {
                    descAnnotation?.javaClass?.getMethod("value")?.invoke(descAnnotation) as? String ?: "No description"
                } catch (e: Exception) {
                    "No description"
                }

                // Extrai parâmetros
                val properties = mutableMapOf<String, GroqParameter>()
                val required = mutableListOf<String>()

                function.valueParameters.forEach { param ->
                    val paramDescAnnotation = param.annotations.find { it is LLMDescription } as? LLMDescription
                    val paramDesc = try {
                        paramDescAnnotation?.javaClass?.getMethod("value")?.invoke(paramDescAnnotation) as? String ?: "No description"
                    } catch (e: Exception) {
                        "No description"
                    }
                    val paramType = when (param.type.toString()) {
                        "kotlin.String", "kotlin.String?" -> "string"
                        "kotlin.Int", "kotlin.Int?", "kotlin.Long", "kotlin.Long?" -> "integer"
                        "kotlin.Float", "kotlin.Float?", "kotlin.Double", "kotlin.Double?" -> "number"
                        "kotlin.Boolean", "kotlin.Boolean?" -> "boolean"
                        else -> "string"
                    }

                    properties[param.name ?: "arg"] = GroqParameter(
                        type = paramType,
                        description = paramDesc
                    )

                    // Se não tem valor padrão, é obrigatório
                    if (!param.isOptional) {
                        required.add(param.name ?: "arg")
                    }
                }

                tools.add(GroqTool(
                    function = GroqFunction(
                        name = functionName,
                        description = description,
                        parameters = GroqFunctionParameters(
                            properties = properties,
                            required = required
                        )
                    )
                ))
            }
        }

        return tools
    }

    /**
     * Executa uma função tool chamada pelo LLM
     */
    private fun executeToolFunction(functionName: String, arguments: Map<String, Any?>): String {
        val pair = toolFunctions[functionName]
        if (pair == null) {
            return "Erro: Função '$functionName' não encontrada"
        }

        val (toolSet, function) = pair

        try {
            // Prepara os argumentos na ordem correta
            val args = mutableListOf<Any?>()
            args.add(toolSet) // primeiro argumento é sempre a instância do objeto

            function.valueParameters.forEach { param ->
                val argValue = arguments[param.name]

                // Converte o tipo se necessário
                val convertedValue = when {
                    argValue == null -> null
                    // Se o parâmetro espera Long mas recebemos Int, converte
                    param.type.toString().startsWith("kotlin.Long") && argValue is Int -> argValue.toLong()
                    // Se o parâmetro espera Int mas recebemos Long, converte
                    param.type.toString().startsWith("kotlin.Int") && argValue is Long -> argValue.toInt()
                    else -> argValue
                }

                args.add(convertedValue)
            }

            // Executa a função
            val result = function.call(*args.toTypedArray())

            return result?.toString() ?: "Função executada com sucesso (sem retorno)"
        } catch (e: Exception) {
            log("ERROR", "Error executing tool function", mapOf(
                "function" to functionName,
                "error" to (e.message ?: "unknown")
            ))
            e.printStackTrace()
            return "Erro ao executar função: ${e.message}"
        }
    }

    /**
     * Processa todos os eventos do Signal (typing, delivery, reações, mensagens normais)
     * Envia tudo para a IA decidir o que fazer
     */
    suspend fun processEvent(
        eventType: String,
        eventData: String,
        senderNumber: String,
        timestamp: Long? = null
    ): String {
        val botNumber = MessageProcessor.getAccountNumber()
        
        val context = """
            EVENTO DO SIGNAL RECEBIDO:
            Tipo: $eventType
            Remetente: $senderNumber
            ${timestamp?.let { "Timestamp: $it" ?: "" }}
            
            Dados do evento:
            $eventData
            
            CONTEXTO:
            - Seu número (bot): ${botNumber ?: "desconhecido"}
            - Este é um evento real do Signal
            - Você pode decidir reagir, responder, ou ignorar
            - Você tem acesso a todas as ferramentas do Signal
        """.trimIndent()

        return processMessage(
            userMessage = context,
            senderNumber = senderNumber,
            messageTimestamp = timestamp ?: System.currentTimeMillis()
        )
    }
}
