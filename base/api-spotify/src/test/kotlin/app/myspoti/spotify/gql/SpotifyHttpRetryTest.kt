/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.spotify.gql

import app.myspoti.spotify.bridge.Bridge
import app.myspoti.spotify.bridge.BridgeHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SpotifyHttpRetryTest {
    private class TokenHost : BridgeHost {
        var counter = 0
        override val messages = MutableSharedFlow<String>(extraBufferCapacity = 64)
        override suspend fun evaluate(script: String) {
            val m = Regex("""Myspoti\.call\((\d+), "([^"]+)", (.*)\)\.catch""").find(script) ?: return
            counter++
            val value = """{"accessToken":"tok$counter","expiresAtMs":${System.currentTimeMillis() + 3_600_000},"clientId":"c1","appVersion":"1.0","isAnonymous":false}"""
            messages.emit("""{"type":"result","id":${m.groupValues[1]},"ok":true,"value":$value}""")
        }
    }

    private fun testClient(handler: (okhttp3.Request) -> Pair<Int, String>): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val r = chain.request()
            if (r.url.host == "clienttoken.spotify.com") {
                return@Interceptor Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("""{"granted_token":{"token":"ct","expires_after_seconds":86400}}""".toResponseBody()).build()
            }
            val (code, body) = handler(r)
            Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(code).message("M")
                .body(body.toResponseBody()).build()
        }).build()

    @Test fun `idempotent GET refreshes token once on 401 and succeeds`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val seenAuth = mutableListOf<String?>()
            val client = testClient { req ->
                val auth = req.header("authorization")
                seenAuth += auth
                if (auth == "Bearer tok1") 401 to "expired" else 200 to """{"ok":true}"""
            }
            val http = SpotifyHttp(client, Bridge(TokenHost(), scope))
            val (code, body) = http.send("GET", "https://api-partner.spotify.com/test")
            assertEquals(200, code)
            assertEquals("""{"ok":true}""", body)
            assertEquals(listOf("Bearer tok1", "Bearer tok2"), seenAuth)
        } finally {
            scope.cancel()
        }
    }

    @Test fun `read-only HttpGql query refreshes token directly on 401 instead of falling back`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val client = testClient { req ->
                if (req.header("authorization") == "Bearer tok1") 401 to "expired"
                else 200 to """{"data":{"home":{"ok":true}}}"""
            }
            val http = SpotifyHttp(client, Bridge(TokenHost(), scope))
            val ops = object : OpsSource { override val ops = GqlOps(mapOf("home" to "h1", "addToPlaylist" to "m1")) }
            var fallbackCalls = 0
            val fallback = object : Gql {
                override suspend fun query(name: String, variables: JsonObject): kotlinx.serialization.json.JsonElement {
                    fallbackCalls++
                    return buildJsonObject {}
                }
            }
            val gql = HttpGql(http, ops, fallback)
            val result = gql.query("home", buildJsonObject {})
            assertEquals(0, fallbackCalls)
            assertEquals(1, gql.direct.get())
            assertEquals("true", result.jsonObject["data"]!!.jsonObject["home"]!!.jsonObject["ok"]!!.jsonPrimitive.content)

            // Non-idempotent write mutation must not retry directly on 401 via HTTP POST loop;
            // it falls back cleanly when returning non-200 (< 500).
            val postClient = testClient { 401 to "expired" }
            val postHttp = SpotifyHttp(postClient, Bridge(TokenHost(), scope))
            val postGql = HttpGql(postHttp, ops, fallback)
            postGql.query("addToPlaylist", buildJsonObject {})
            assertEquals(1, fallbackCalls)
        } finally {
            scope.cancel()
        }
    }
}
