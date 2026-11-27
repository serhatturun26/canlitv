package com.mlmacro.adaptive

import kotlin.math.exp
import kotlin.random.Random

data class MacroAction(
    val id: String,
    val x: Float,
    val y: Float,
    val delayMs: Long
)

class LearningMacroEngine(
    private val actions: List<MacroAction>,
    private val storage: WeightStorage? = null,
    private val learningRate: Double = 0.25,
    private val explorationRate: Double = 0.20
) {
    private val weights: MutableMap<String, MutableMap<String, Double>> =
        storage?.load() ?: mutableMapOf()

    private fun ensureState(stateKey: String): MutableMap<String, Double> {
        return weights.getOrPut(stateKey) {
            actions.associate { it.id to 0.0 }.toMutableMap()
        }
    }

    fun selectAction(stateKey: String): MacroAction {
        val stateWeights = ensureState(stateKey)

        if (Random.nextDouble() < explorationRate) {
            return actions.random()
        }

        val maxW = stateWeights.values.maxOrNull() ?: 0.0
        val expMap = stateWeights.mapValues { (_, w) -> exp((w - maxW).coerceIn(-10.0, 10.0)) }
        val totalExp = expMap.values.sum()

        var pick = Random.nextDouble() * totalExp
        for (action in actions) {
            pick -= (expMap[action.id] ?: 0.0)
            if (pick <= 0.0) return action
        }
        return actions.last()
    }

    fun updateReward(stateKey: String, actionId: String, reward: Double) {
        val stateWeights = ensureState(stateKey)
        val current = stateWeights[actionId] ?: 0.0
        val updated = (current + learningRate * (reward - current)).coerceIn(-5.0, 10.0)
        stateWeights[actionId] = updated
        storage?.save(weights)
    }

    fun getBestSummary(): String {
        if (weights.isEmpty()) return "Henüz öğrenilmiş veri yok."
        return weights.entries.joinToString("\n") { (state, map) ->
            val best = map.maxByOrNull { it.value }
            "$state -> en iyi: ${best?.key ?: "-"} (${String.format("%.2f", best?.value ?: 0.0)})"
        }
    }
}
