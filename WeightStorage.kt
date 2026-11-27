package com.mlmacro.adaptive

import android.content.Context
import org.json.JSONObject

class WeightStorage(context: Context) {

    private val prefs = context.getSharedPreferences("ml_macro_weights", Context.MODE_PRIVATE)

    fun save(weights: Map<String, Map<String, Double>>) {
        val root = JSONObject()
        for ((stateKey, actionMap) in weights) {
            val stateObj = JSONObject()
            for ((actionId, score) in actionMap) {
                stateObj.put(actionId, score)
            }
            root.put(stateKey, stateObj)
        }
        prefs.edit().putString("weights_json", root.toString()).apply()
    }

    fun load(): MutableMap<String, MutableMap<String, Double>> {
        val raw = prefs.getString("weights_json", null) ?: return mutableMapOf()
        val result = mutableMapOf<String, MutableMap<String, Double>>()
        return try {
            val root = JSONObject(raw)
            val stateKeys = root.keys()
            while (stateKeys.hasNext()) {
                val stateKey = stateKeys.next()
                val stateObj = root.optJSONObject(stateKey) ?: continue
                val actionMap = mutableMapOf<String, Double>()
                val actionKeys = stateObj.keys()
                while (actionKeys.hasNext()) {
                    val actionId = actionKeys.next()
                    actionMap[actionId] = stateObj.optDouble(actionId, 0.0)
                }
                result[stateKey] = actionMap
            }
            result
        } catch (_: Exception) {
            mutableMapOf()
        }
    }
}
