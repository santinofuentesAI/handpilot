package com.mobilebot.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Generates standard A2A 1.0 Agent Card JSON describing a local [BotProfile]'s identity,
 * granted tools/skills, and on-device biometric security posture.
 */
object AgentCardGenerator {
    private val prettyJson = Json { prettyPrint = true }

    fun toA2a1Json(bot: BotProfile, allTools: List<AgentToolSpec>): String {
        val grantedTools = if (bot.allowedTools == null) {
            allTools
        } else {
            allTools.filter { it.name in bot.allowedTools }
        }
        val card = buildJsonObject {
            put("protocolVersion", "1.0")
            put("id", bot.id)
            put("name", bot.name)
            put("description", bot.role)
            put("executionMode", bot.brainConfig.mode.name)
            put("localModel", bot.brainConfig.localModelId)
            put("onDeviceOnly", bot.brainConfig.mode == BrainMode.LOCAL_ONLY)
            putJsonObject("capabilities") {
                put("streaming", true)
                put("offlineCapable", true)
                put("biometricApprovalGate", true)
                put("botInputTaintIsolation", true)
            }
            put(
                "skills",
                buildJsonArray {
                    for (t in grantedTools) {
                        add(
                            buildJsonObject {
                                put("id", t.name)
                                put("description", t.description)
                                put("category", t.category.name)
                                put("grant", (bot.policyConfig.toolOverrides[t.name]?.name ?: "POLICY_DEFAULT"))
                            }
                        )
                    }
                },
            )
        }
        return prettyJson.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), card)
    }
}
