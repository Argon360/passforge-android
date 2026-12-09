package com.passforge.core.alias

import com.passforge.core.crypto.PassForgeJson
import com.passforge.core.generators.UsernameGenerator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class AliasRelayProvider(val label: String, val defaultBaseUrl: String) {
    LocalOnly("Local Catch-All / Placeholder", ""),
    SimpleLogin("SimpleLogin", "https://app.simplelogin.io"),
    AddyIo("addy.io (AnonAddy)", "https://app.addy.io"),
    Cloudflare("Cloudflare Email Routing", "https://api.cloudflare.com")
}

data class AliasRelayConfig(
    val provider: AliasRelayProvider = AliasRelayProvider.LocalOnly,
    val apiToken: String = "",
    val baseUrl: String = "",
    val zoneOrDomain: String = "",
    val forwardToEmail: String = ""
) {
    val isRemoteRelayConfigured: Boolean
        get() = provider != AliasRelayProvider.LocalOnly && apiToken.isNotBlank()

    fun resolvedBaseUrl(): String =
        baseUrl.trim().trimEnd('/').ifEmpty { provider.defaultBaseUrl }
}

data class RelayAliasResult(
    val email: String,
    val remoteId: String,
    val forwardToEmail: String,
    val domain: String,
    val enabled: Boolean,
    val provider: AliasRelayProvider
)

/**
 * Pure-Kotlin HTTP client for provisioning and toggling real email forwarding aliases
 * via SimpleLogin, addy.io (AnonAddy), or Cloudflare Email Routing using user-owned credentials.
 */
object EmailAliasRelayEngine {

    fun testConnection(config: AliasRelayConfig): Result<String> = runCatching {
        require(config.provider != AliasRelayProvider.LocalOnly) { "Select a remote relay provider first" }
        require(config.apiToken.isNotBlank()) { "API token is required" }
        val base = config.resolvedBaseUrl()
        when (config.provider) {
            AliasRelayProvider.SimpleLogin -> {
                val resp = httpJson("GET", "$base/api/user_info", mapOf("Authentication" to config.apiToken))
                val obj = PassForgeJson.parseToJsonElement(resp).jsonObject
                val name = obj["name"]?.jsonPrimitive?.contentOrNull
                    ?: obj["email"]?.jsonPrimitive?.contentOrNull
                    ?: "Connected"
                "SimpleLogin connected ($name)"
            }
            AliasRelayProvider.AddyIo -> {
                val resp = httpJson(
                    "GET",
                    "$base/api/v1/account-details",
                    mapOf(
                        "Authorization" to "Bearer ${config.apiToken}",
                        "X-Requested-With" to "XMLHttpRequest"
                    )
                )
                val obj = PassForgeJson.parseToJsonElement(resp).jsonObject["data"]?.jsonObject
                val user = obj?.get("username")?.jsonPrimitive?.contentOrNull ?: "Connected"
                "addy.io connected ($user)"
            }
            AliasRelayProvider.Cloudflare -> {
                val zoneId = parseCloudflareZoneId(config.zoneOrDomain)
                require(zoneId.isNotBlank()) { "Cloudflare Zone ID is required" }
                val resp = httpJson(
                    "GET",
                    "$base/client/v4/zones/$zoneId/email/routing",
                    mapOf("Authorization" to "Bearer ${config.apiToken}")
                )
                val obj = PassForgeJson.parseToJsonElement(resp).jsonObject
                require(obj["success"]?.jsonPrimitive?.booleanOrNull == true) {
                    "Cloudflare Email Routing check failed"
                }
                val enabled = obj["result"]?.jsonObject?.get("enabled")?.jsonPrimitive?.booleanOrNull == true
                if (enabled) "Cloudflare Email Routing enabled" else "Cloudflare connected (enable Email Routing in dashboard)"
            }
            AliasRelayProvider.LocalOnly -> "Local mode"
        }
    }

    fun createAlias(
        config: AliasRelayConfig,
        prefixHint: String,
        defaultAliasDomain: String,
        note: String = ""
    ): Result<RelayAliasResult> = runCatching {
        require(config.isRemoteRelayConfigured) { "Configure an email relay API token in Settings first" }
        val base = config.resolvedBaseUrl()
        when (config.provider) {
            AliasRelayProvider.SimpleLogin -> createSimpleLoginAlias(base, config, prefixHint, note)
            AliasRelayProvider.AddyIo -> createAddyIoAlias(base, config, prefixHint, defaultAliasDomain, note)
            AliasRelayProvider.Cloudflare -> createCloudflareAlias(base, config, prefixHint, defaultAliasDomain)
            AliasRelayProvider.LocalOnly -> error("No remote relay selected")
        }
    }

    fun setAliasEnabled(
        config: AliasRelayConfig,
        remoteId: String,
        targetEnabled: Boolean
    ): Result<Boolean> = runCatching {
        require(config.isRemoteRelayConfigured) { "Relay provider not configured" }
        require(remoteId.isNotBlank()) { "Missing relay alias ID" }
        val base = config.resolvedBaseUrl()
        when (config.provider) {
            AliasRelayProvider.SimpleLogin -> {
                val infoRaw = httpJson("GET", "$base/api/aliases/$remoteId", mapOf("Authentication" to config.apiToken))
                val current = PassForgeJson.parseToJsonElement(infoRaw).jsonObject["enabled"]?.jsonPrimitive?.booleanOrNull
                if (current == targetEnabled) {
                    targetEnabled
                } else {
                    val toggledRaw = httpJson(
                        "POST",
                        "$base/api/aliases/$remoteId/toggle",
                        mapOf("Authentication" to config.apiToken),
                        body = "{}"
                    )
                    PassForgeJson.parseToJsonElement(toggledRaw).jsonObject["enabled"]?.jsonPrimitive?.booleanOrNull
                        ?: targetEnabled
                }
            }
            AliasRelayProvider.AddyIo -> {
                val headers = mapOf(
                    "Authorization" to "Bearer ${config.apiToken}",
                    "X-Requested-With" to "XMLHttpRequest"
                )
                if (targetEnabled) {
                    val payload = buildJsonObject { put("id", remoteId) }.toString()
                    httpJson("POST", "$base/api/v1/active-aliases", headers, payload)
                } else {
                    httpJson("DELETE", "$base/api/v1/active-aliases/$remoteId", headers)
                }
                targetEnabled
            }
            AliasRelayProvider.Cloudflare -> {
                val zoneId = parseCloudflareZoneId(config.zoneOrDomain)
                require(zoneId.isNotBlank()) { "Cloudflare Zone ID is required" }
                val headers = mapOf("Authorization" to "Bearer ${config.apiToken}")
                val existingRaw = httpJson("GET", "$base/client/v4/zones/$zoneId/email/routing/rules/$remoteId", headers)
                val existing = PassForgeJson.parseToJsonElement(existingRaw).jsonObject["result"]?.jsonObject
                    ?: error("Cloudflare rule not found")
                val updated = buildJsonObject {
                    put("name", existing["name"]?.jsonPrimitive?.contentOrNull ?: "PassForge Alias")
                    put("enabled", targetEnabled)
                    existing["matchers"]?.let { put("matchers", it) }
                    existing["actions"]?.let { put("actions", it) }
                }.toString()
                val putRaw = httpJson("PUT", "$base/client/v4/zones/$zoneId/email/routing/rules/$remoteId", headers, updated)
                val putObj = PassForgeJson.parseToJsonElement(putRaw).jsonObject
                require(putObj["success"]?.jsonPrimitive?.booleanOrNull == true) { "Cloudflare rule update failed" }
                targetEnabled
            }
            AliasRelayProvider.LocalOnly -> targetEnabled
        }
    }

    private fun createSimpleLoginAlias(
        base: String,
        config: AliasRelayConfig,
        prefixHint: String,
        note: String
    ): RelayAliasResult {
        val headers = mapOf("Authentication" to config.apiToken)
        val encodedHint = URLEncoder.encode(prefixHint.ifBlank { "passforge" }, "UTF-8")
        val payload = buildJsonObject {
            put("note", note.ifBlank { prefixHint })
        }.toString()
        val resp = httpJson("POST", "$base/api/alias/random/new?hostname=$encodedHint", headers, payload)
        val obj = PassForgeJson.parseToJsonElement(resp).jsonObject
        val email = obj["email"]?.jsonPrimitive?.contentOrNull
            ?: error("SimpleLogin did not return an alias email")
        val id = obj["id"]?.jsonPrimitive?.contentOrNull
            ?: error("SimpleLogin did not return an alias ID")
        val mailbox = (obj["mailboxes"] as? JsonArray)
            ?.firstOrNull()
            ?.let { (it as? JsonObject)?.get("email")?.jsonPrimitive?.contentOrNull }
            ?: config.forwardToEmail
        val enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
        val domain = email.substringAfter("@", "")
        return RelayAliasResult(email, id, mailbox, domain, enabled, AliasRelayProvider.SimpleLogin)
    }

    private fun createAddyIoAlias(
        base: String,
        config: AliasRelayConfig,
        prefixHint: String,
        defaultAliasDomain: String,
        note: String
    ): RelayAliasResult {
        val domain = config.zoneOrDomain.trim().ifEmpty {
            defaultAliasDomain.takeIf { it.isNotBlank() && it != "alias.local" }.orEmpty()
        }
        require(domain.isNotBlank()) { "Set your addy.io domain (e.g. you.anonaddy.com) in Relay Settings" }
        val headers = mapOf(
            "Authorization" to "Bearer ${config.apiToken}",
            "X-Requested-With" to "XMLHttpRequest"
        )
        val payload = buildJsonObject {
            put("domain", domain)
            put("description", note.ifBlank { prefixHint.ifBlank { "PassForge" } })
        }.toString()
        val resp = httpJson("POST", "$base/api/v1/aliases", headers, payload)
        val data = PassForgeJson.parseToJsonElement(resp).jsonObject["data"]?.jsonObject
            ?: error("addy.io response missing data")
        val email = data["email"]?.jsonPrimitive?.contentOrNull
            ?: error("addy.io response missing email")
        val id = data["id"]?.jsonPrimitive?.contentOrNull
            ?: error("addy.io response missing alias ID")
        val active = data["active"]?.jsonPrimitive?.booleanOrNull ?: true
        return RelayAliasResult(email, id, config.forwardToEmail, domain, active, AliasRelayProvider.AddyIo)
    }

    private fun createCloudflareAlias(
        base: String,
        config: AliasRelayConfig,
        prefixHint: String,
        defaultAliasDomain: String
    ): RelayAliasResult {
        val zoneId = parseCloudflareZoneId(config.zoneOrDomain)
        val explicitDomain = config.zoneOrDomain.substringAfter("|", "").trim()
        val domain = explicitDomain.ifEmpty {
            defaultAliasDomain.takeIf { it.isNotBlank() && it != "alias.local" }.orEmpty()
        }
        require(zoneId.isNotBlank()) { "Cloudflare Zone ID is required (enter Zone ID or ZoneID|yourdomain.com)" }
        require(domain.isNotBlank()) { "Set Default Alias Domain to your Cloudflare-routed domain" }
        require(config.forwardToEmail.contains("@")) { "Destination forwarding email is required for Cloudflare routing" }

        val alias = UsernameGenerator.generateAliasEmail(prefixHint, domain)
        val payload = buildJsonObject {
            put("name", "PassForge: $alias")
            put("enabled", true)
            put(
                "matchers",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "literal")
                            put("field", "to")
                            put("value", alias)
                        }
                    )
                }
            )
            put(
                "actions",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "forward")
                            put(
                                "value",
                                buildJsonArray {
                                    add(JsonPrimitive(config.forwardToEmail.trim()))
                                }
                            )
                        }
                    )
                }
            )
        }.toString()

        val resp = httpJson(
            "POST",
            "$base/client/v4/zones/$zoneId/email/routing/rules",
            mapOf("Authorization" to "Bearer ${config.apiToken}"),
            payload
        )
        val root = PassForgeJson.parseToJsonElement(resp).jsonObject
        require(root["success"]?.jsonPrimitive?.booleanOrNull == true) {
            val errs = root["errors"]?.toString().orEmpty()
            "Cloudflare routing rule creation failed: $errs"
        }
        val result = root["result"]?.jsonObject ?: error("Missing Cloudflare rule result")
        val ruleId = result["id"]?.jsonPrimitive?.contentOrNull ?: error("Missing rule ID")
        val enabled = result["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
        return RelayAliasResult(alias, ruleId, config.forwardToEmail.trim(), domain, enabled, AliasRelayProvider.Cloudflare)
    }

    private fun parseCloudflareZoneId(raw: String): String =
        raw.substringBefore("|").trim()

    private fun httpJson(
        method: String,
        urlString: String,
        headers: Map<String, String>,
        body: String? = null
    ): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.encodeToByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) {
                error("HTTP $code from relay: ${text.take(240)}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
