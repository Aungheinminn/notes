package com.aungheinmin.notes.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime

/** Whether the server lets the account sync. It is decided there, by hand; the app can only ask. */
enum class SyncAccess {
    NONE, REQUESTED, APPROVED, BLOCKED;

    companion object {
        /** A server from before sync needed approval says nothing, and lets everyone sync. */
        fun parse(user: JSONObject): SyncAccess {
            if (!user.has("syncStatus")) return APPROVED
            val status = user.optString("syncStatus")
            return entries.firstOrNull { it.name.equals(status, ignoreCase = true) } ?: NONE
        }
    }
}

data class AuthSession(val token: String, val expiresAt: Long, val userId: String, val syncAccess: SyncAccess)

/** The server answered with an error status. [code] is the `error` field of its JSON body, if it had one. */
class AuthApiException(val status: Int, val code: String?) : IOException("HTTP $status${code?.let { " ($it)" } ?: ""}")

/** The account endpoints of the Notes backend. Network failures throw [IOException]. */
interface AuthApi {
    /** Null when the server doesn't have this account, which it then stores nothing about. */
    suspend fun signInWithGoogle(idToken: String): AuthSession?

    /** Makes the server account if there is none and asks for sync; an earlier decision stands. */
    suspend fun requestSync(idToken: String): AuthSession

    /** Throws [AuthApiException] with status 401 when the server no longer accepts [token]. */
    suspend fun me(token: String): SyncAccess

    suspend fun deleteMe(token: String)
}

class HttpAuthApi(baseUrl: String) : AuthApi {
    private val baseUrl = baseUrl.trimEnd('/')

    override suspend fun signInWithGoogle(idToken: String): AuthSession? = try {
        authenticate(idToken, "signIn")
    } catch (e: AuthApiException) {
        if (e.code != "unknown_user") throw e
        null
    }

    override suspend fun requestSync(idToken: String): AuthSession = authenticate(idToken, "requestSync")

    private suspend fun authenticate(idToken: String, mode: String): AuthSession {
        val body = JSONObject().put("idToken", idToken).put("mode", mode).toString()
        return parseAuthSession(request("POST", "/api/auth/google", body = body))
    }

    override suspend fun me(token: String): SyncAccess = parseSyncAccess(request("GET", "/api/me", token = token))

    override suspend fun deleteMe(token: String) {
        request("DELETE", "/api/me", token = token)
    }

    private suspend fun request(method: String, path: String, body: String? = null, token: String? = null): String =
        withContext(Dispatchers.IO) {
            val connection = URL(baseUrl + path).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.setRequestProperty("Accept", "application/json")
                if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) throw AuthApiException(status, parseErrorCode(text))
                text
            } finally {
                connection.disconnect()
            }
        }

    private companion object {
        const val TIMEOUT_MS = 15_000
    }
}

/** Parses the body of `POST /api/auth/google`. Throws [IOException] if it isn't the expected shape. */
fun parseAuthSession(json: String): AuthSession = try {
    val root = JSONObject(json)
    AuthSession(
        token = root.getString("token"),
        expiresAt = OffsetDateTime.parse(root.getString("expiresAt")).toInstant().toEpochMilli(),
        userId = root.getJSONObject("user").getString("id"),
        syncAccess = SyncAccess.parse(root.getJSONObject("user")),
    )
} catch (e: JSONException) {
    throw IOException("Unexpected sign-in response", e)
} catch (e: java.time.format.DateTimeParseException) {
    throw IOException("Unexpected sign-in response", e)
}

/** Parses the body of `GET /api/me`. Throws [IOException] if it isn't JSON. */
fun parseSyncAccess(json: String): SyncAccess = try {
    SyncAccess.parse(JSONObject(json))
} catch (e: JSONException) {
    throw IOException("Unexpected account response", e)
}

fun parseErrorCode(json: String): String? =
    runCatching { JSONObject(json).optString("error").takeIf { it.isNotEmpty() } }.getOrNull()
