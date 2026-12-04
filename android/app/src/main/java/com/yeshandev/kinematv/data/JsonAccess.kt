package com.yeshandev.kinematv.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** Small, null-safe readers for provider JSON. A wrong type reads as absent. */
fun JsonElement?.obj(): JsonObject? = this as? JsonObject
fun JsonElement?.arr(): JsonArray? = this as? JsonArray
operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)?.takeUnless { it is JsonNull }

fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
fun JsonElement?.text(): String? = str()?.trim()?.takeIf { it.isNotEmpty() }
fun JsonElement?.long(): Long? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
fun JsonElement?.bool(): Boolean? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull

/** An ID that may be sent as a string or a number. */
fun JsonElement?.idString(): String? = text() ?: long()?.toString()

fun JsonElement?.strings(): List<String> = arr()?.mapNotNull { it.text() } ?: emptyList()

/** A `director`-style field: a comma-separated string or an array. */
fun JsonElement?.names(): List<String> =
    str()?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: strings()

/**
 * An image URL with a host and no user info, always HTTPS: the app allows no
 * cleartext traffic, so a plain `http` link is asked for over HTTPS instead.
 */
fun imageUrl(value: String?): String? {
    if (value.isNullOrBlank() || value.length > 4096) return null
    val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()
    if (scheme !in setOf("http", "https") || uri.host.isNullOrEmpty() || uri.userInfo != null) return null
    return if (scheme == "http") "https" + value.substring(4) else value
}

val HASH = Regex("[0-9a-fA-F]{40}")
