package com.patreondl.app.api

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

fun JsonElement?.asObject(): JsonObject? = this as? JsonObject
fun JsonElement?.asArray(): JsonArray? = this as? JsonArray

fun JsonObject.obj(key: String): JsonObject? = this[key].asObject()

fun JsonObject.str(key: String): String? {
    val value = this[key]
    return if (value is JsonPrimitive && value !is JsonNull) value.contentOrNull?.ifBlank { null } else null
}

fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

val JsonObject.attributes: JsonObject get() = obj("attributes") ?: JsonObject(emptyMap())

/** Réponse JSON:API : ressources dans `data`, ressources liées dans `included`. */
class JsonApiDocument(private val root: JsonObject) {
    private val included: Map<Pair<String, String>, JsonObject> = buildMap {
        root["included"].asArray()?.forEach { element ->
            val resource = element.asObject() ?: return@forEach
            val type = resource.str("type") ?: return@forEach
            val id = resource.str("id") ?: return@forEach
            put(type to id, resource)
        }
    }

    val single: JsonObject? get() = root.obj("data")
    val list: List<JsonObject> get() = root["data"].asArray()?.mapNotNull { it.asObject() }.orEmpty()
    val next: String? get() = root.obj("links")?.str("next")
    val total: Int?
        get() {
            val meta = root.obj("meta") ?: return null
            val value = meta.obj("pagination")?.get("total") ?: meta["count"]
            return (value as? JsonPrimitive)?.intOrNull
        }

    fun related(resource: JsonObject, relationship: String): List<JsonObject> {
        val data = resource.obj("relationships")?.obj(relationship)?.get("data") ?: return emptyList()
        val refs = when (data) {
            is JsonArray -> data.mapNotNull { it.asObject() }
            is JsonObject -> listOf(data)
            else -> emptyList()
        }
        return refs.mapNotNull { ref ->
            val type = ref.str("type") ?: return@mapNotNull null
            val id = ref.str("id") ?: return@mapNotNull null
            included[type to id]
        }
    }

    fun resource(type: String, id: String): JsonObject? = included[type to id]

    fun relatedOne(resource: JsonObject, relationship: String): JsonObject? =
        related(resource, relationship).firstOrNull()
}
