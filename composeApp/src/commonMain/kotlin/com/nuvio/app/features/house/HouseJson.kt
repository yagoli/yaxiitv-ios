package com.nuvio.app.features.house

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal val houseJson = Json { ignoreUnknownKeys = true; isLenient = true }

internal fun parseObject(text: String): JsonObject? =
    runCatching { houseJson.parseToJsonElement(text) as? JsonObject }.getOrNull()

internal fun JsonObject.child(name: String): JsonObject? = this[name] as? JsonObject

internal fun JsonObject.items(name: String): List<JsonObject> =
    (this[name] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

internal fun JsonObject.text(name: String): String? = this[name].asText()

private fun JsonElement?.asText(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }
