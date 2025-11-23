package signalbot.tools

import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

/**
 * Ferramenta de calculadora simples para demonstrar o uso de @Tool e @LLMDescription do Koog 0.5.0
 */
@LLMDescription("Ferramentas para realizar operações matemáticas básicas")
class CalculatorTools : ToolSet {

    @Tool
    @LLMDescription("Adiciona dois números e retorna o resultado")
    fun add(
        @LLMDescription("Primeiro número") a: Float,
        @LLMDescription("Segundo número") b: Float
    ): String {
        return (a + b).toString()
    }

    @Tool
    @LLMDescription("Subtrai o segundo número do primeiro e retorna o resultado")
    fun subtract(
        @LLMDescription("Número do qual subtrair") a: Float,
        @LLMDescription("Número a subtrair") b: Float
    ): String {
        return (a - b).toString()
    }

    @Tool
    @LLMDescription("Multiplica dois números e retorna o resultado")
    fun multiply(
        @LLMDescription("Primeiro número") a: Float,
        @LLMDescription("Segundo número") b: Float
    ): String {
        return (a * b).toString()
    }

    @Tool
    @LLMDescription("Divide o primeiro número pelo segundo")
    fun divide(
        @LLMDescription("Numerador") a: Float,
        @LLMDescription("Denominador") b: Float
    ): String {
        if (b == 0.0f) {
            return "Erro: Não é possível dividir por zero"
        }
        return (a / b).toString()
    }
}
