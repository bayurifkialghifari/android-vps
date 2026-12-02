package com.karuhundeveloper.androidvps.core

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class CloudflareException(message: String) : Exception(message)

data class CfAccount(val id: String, val name: String)

data class CfZone(val id: String, val name: String, val accountId: String = "")

data class CfTunnel(val id: String, val name: String, val status: String)

data class CfIngress(
    val hostname: String?,
    val service: String?,
    val raw: JSONObject,
)

data class CfTunnelConfig(
    val raw: JSONObject,
    val ingress: List<CfIngress>,
)

/**
 * Minimal Cloudflare API client for tunnel ingress and DNS records.
 *
 * The token is held in memory only; TunnelManager stores it in encrypted preferences.
 * Every call checks Cloudflare's `success` flag so callers can show the real error text.
 */
class CloudflareApi(private val token: String) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    fun verify(): String {
        val result = call("GET", "/user/tokens/verify")
        return result.optJSONObject("result")?.optString("status") ?: "unknown"
    }

    fun accounts(): List<CfAccount> {
        val array = call("GET", "/accounts?per_page=50").optJSONArray("result") ?: JSONArray()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                add(CfAccount(item.optString("id"), item.optString("name")))
            }
        }
    }

    fun zones(): List<CfZone> {
        val array = call("GET", "/zones?per_page=100").optJSONArray("result") ?: JSONArray()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                add(
                    CfZone(
                        id = item.optString("id"),
                        name = item.optString("name"),
                        accountId = item.optJSONObject("account")?.optString("id").orEmpty(),
                    )
                )
            }
        }
    }

    fun tunnels(accountId: String): List<CfTunnel> {
        val array = call("GET", "/accounts/$accountId/cfd_tunnel?is_deleted=false&per_page=100")
            .optJSONArray("result") ?: JSONArray()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                add(
                    CfTunnel(
                        id = item.optString("id"),
                        name = item.optString("name"),
                        status = item.optString("status"),
                    )
                )
            }
        }
    }

    fun tunnelConfig(accountId: String, tunnelId: String): CfTunnelConfig {
        val result = call("GET", "/accounts/$accountId/cfd_tunnel/$tunnelId/configurations")
            .optJSONObject("result")
        val config = result?.optJSONObject("config") ?: JSONObject()
        val array = config.optJSONArray("ingress") ?: JSONArray()
        val ingress = buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                add(
                    CfIngress(
                        hostname = item.optString("hostname").takeIf { it.isNotBlank() },
                        service = item.optString("service").takeIf { it.isNotBlank() },
                        raw = item,
                    )
                )
            }
        }
        return CfTunnelConfig(config, ingress)
    }

    fun putTunnelConfig(accountId: String, tunnelId: String, config: JSONObject) {
        call(
            "PUT",
            "/accounts/$accountId/cfd_tunnel/$tunnelId/configurations",
            JSONObject().put("config", config),
        )
    }

    /** Returns the connector token for a tunnel, so the app can switch to it without copy-paste. */
    fun tunnelToken(accountId: String, tunnelId: String): String {
        val result = call("GET", "/accounts/$accountId/cfd_tunnel/$tunnelId/token").opt("result")
        return when (result) {
            is String -> result
            is JSONObject -> result.optString("token")
            else -> ""
        }
    }

    fun dnsRecords(zoneId: String, hostname: String): List<JSONObject> {
        val name = URLEncoder.encode(hostname, "UTF-8")
        val array = call("GET", "/zones/$zoneId/dns_records?type=CNAME&name=$name&per_page=50")
            .optJSONArray("result") ?: JSONArray()
        return buildList {
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { add(it) }
            }
        }
    }

    fun allDnsRecords(zoneId: String): List<JSONObject> {
        val array = call("GET", "/zones/$zoneId/dns_records?per_page=100")
            .optJSONArray("result") ?: JSONArray()
        return buildList {
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { add(it) }
            }
        }
    }

    fun createDns(zoneId: String, hostname: String, tunnelId: String): JSONObject {
        val result = call(
            "POST",
            "/zones/$zoneId/dns_records",
            dnsBody(hostname, tunnelId),
        )
        return result.optJSONObject("result") ?: JSONObject()
    }

    fun updateDns(zoneId: String, recordId: String, hostname: String, tunnelId: String) {
        call("PUT", "/zones/$zoneId/dns_records/$recordId", dnsBody(hostname, tunnelId))
    }

    fun deleteDns(zoneId: String, recordId: String) {
        call("DELETE", "/zones/$zoneId/dns_records/$recordId")
    }

    private fun dnsBody(hostname: String, tunnelId: String): JSONObject = JSONObject()
        .put("type", "CNAME")
        .put("name", hostname)
        .put("content", "$tunnelId.cfargotunnel.com")
        .put("proxied", true)
        .put("ttl", 1)
        .put("comment", "AndroidVPS")

    private fun call(method: String, path: String, body: JSONObject? = null): JSONObject {
        val builder = Request.Builder()
            .url("https://api.cloudflare.com/client/v4$path")
            .header("Authorization", "Bearer $token")
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(
                (body ?: JSONObject()).toString().toRequestBody(JSON)
            )
            "PUT" -> builder.put(
                (body ?: JSONObject()).toString().toRequestBody(JSON)
            )
            "DELETE" -> builder.delete()
            else -> throw CloudflareException("Unsupported method $method")
        }
        client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(text) }.getOrElse {
                throw CloudflareException("Cloudflare returned HTTP ${response.code}.")
            }
            if (!json.optBoolean("success", false)) {
                val errors = json.optJSONArray("errors")
                val message = errors?.optJSONObject(0)?.optString("message").orEmpty()
                throw CloudflareException(
                    message.ifBlank { "Cloudflare returned HTTP ${response.code}." }
                )
            }
            return json
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
