package com.aungheinmin.notes.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime

data class AuthSession(val token: String, val expiresAt: Long, val userId: String)

/** The server answered with an error status. [code] is the `error` field of its JSON body, if it had one. */
class AuthApiException(val status: Int, val code: String?) : IOException("HTTP $status${code?.let { " ($it)" } ?: ""}")

/** The account endpoints of the Notes backend. Network failures throw [IOException]. */
interface AuthApi {
    suspend fun signInWithGoogle(idToken: String): AuthSession

    /** Throws [AuthApiException] with status 401 when the server no longer accepts [token]. */
    suspend fun me(token: String)

    suspend fun deleteMe(token: String)
}

class HttpAuthApi(baseUrl: String) : AuthApi {
    private val baseUrl = baseUrl.trimEnd('/')

    override suspend fun signInWithGoogle(idToken: String): AuthSession {
        val body = JSONObject().put("idToken", idToken).toString()
        return parseAuthSession(request("POST", "/api/auth/google", body = body))
    }

    override suspend fun me(token: String) {
        request("GET", "/api/me", token = token)
    }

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
    )
} catch (e: JSONException) {
    throw IOException("Unexpected sign-in response", e)
} catch (e: java.time.format.DateTimeParseException) {
    throw IOException("Unexpected sign-in response", e)
}

fun parseErrorCode(json: String): String? =
    runCatching { JSONObject(json).optString("error").takeIf { it.isNotEmpty() } }.getOrNull()
