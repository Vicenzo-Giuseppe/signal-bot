package signalbot.tools

import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

/**
 * Ferramenta simulada de clima para demonstrar tools mais complexas do Koog 0.5.0
 */
@LLMDescription("Ferramentas para obter informações climáticas simuladas")
class WeatherTools : ToolSet {

    @Tool
    @LLMDescription("Obtém o clima atual para uma localização específica. Retorna dados fictícios para demonstração.")
    fun getCurrentWeather(
        @LLMDescription("A cidade e estado, por exemplo: 'São Paulo, SP'")
        location: String
    ): String {
        // Simulação de dados de clima
        val temperature = when (location.lowercase()) {
            "são paulo, sp", "sao paulo, sp" -> 22.0
            "rio de janeiro, rj" -> 28.0
            "curitiba, pr" -> 18.0
            "salvador, ba" -> 30.0
            else -> 20.0
        }

        val condition = when {
            temperature > 30.0 -> "ensolarado"
            temperature > 20.0 -> "parcialmente nublado"
            else -> "nublado"
        }

        return "Clima em $location: ${temperature}°C, $condition, umidade: 65%"
    }

    @Tool
    @LLMDescription("Obtém a previsão do tempo para os próximos dias. Esta é uma ferramenta simulada.")
    fun getForecast(
        @LLMDescription("A cidade e estado")
        location: String,
        @LLMDescription("Número de dias para a previsão (1-7)")
        days: Int
    ): String {
        val validDays = days.coerceIn(1, 7)
        val forecast = (1..validDays).joinToString("\n") { day ->
            val high = 25.0 + day
            val low = 15.0 + day
            val condition = if (day % 2 == 0) "ensolarado" else "nublado"
            "Dia $day: Máxima ${high}°C, Mínima ${low}°C, $condition"
        }

        return "Previsão para $location nos próximos $validDays dias:\n$forecast"
    }
}
