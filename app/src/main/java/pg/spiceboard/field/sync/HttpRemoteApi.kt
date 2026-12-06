package pg.spiceboard.field.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed interface EnrollResult {
    data class Enrolled(val config: ServerConfig) : EnrollResult
    data object BadCode : EnrollResult
    data object Unreachable : EnrollResult
    data class ServerError(val status: Int) : EnrollResult
}

/**
 * Uploads to the Spice Board server over HTTPS with the phone's device token.
 * Plain HttpURLConnection: one POST every few hours does not justify an HTTP library.
 */
class HttpRemoteApi(private val store: ServerConfigStore) : RemoteApi {

    override suspend fun push(batch: SyncBatch): PushResult {
        val config = store.get() ?: return PushResult.NotConfigured
        return withContext(Dispatchers.IO) {
            try {
                val (code, body) = post("${config.baseUrl}/api/v1/sync/push", SyncJson.encode(batch), config.deviceToken)
                when {
                    code == 200 -> SyncJson.decodePushResponse(body)
                    code == 401 || code == 403 -> PushResult.Unauthorized
                    code == 413 || code == 400 || code == 422 -> PushResult.Failed(retryable = false, message = "HTTP $code")
                    else -> PushResult.Failed(retryable = true, message = "HTTP $code")
                }
            } catch (e: IOException) {
                PushResult.Failed(retryable = true, message = e.javaClass.simpleName)
            } catch (e: JSONException) {
                PushResult.Failed(retryable = true, message = "Bad server reply")
            }
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 90_000

        /** Returns (HTTP status, response body). Throws IOException on network failure. */
        internal fun post(url: String, json: JSONObject, bearer: String?): Pair<Int, String> {
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.doOutput = true
                conn.instanceFollowRedirects = false // never resend the token to another host
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Accept", "application/json")
                if (bearer != null) conn.setRequestProperty("Authorization", "Bearer $bearer")
                val bytes = json.toString().toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                return code to body
            } finally {
                conn.disconnect()
            }
        }

        /** One-time enrolment with a code made in the Board dashboard. */
        suspend fun enroll(baseUrl: String, code: String, deviceId: String, label: String): EnrollResult =
            withContext(Dispatchers.IO) {
                val body = JSONObject().put("code", code.trim()).put("device_id", deviceId).put("label", label.trim())
                try {
                    val (status, reply) = post("$baseUrl/api/v1/devices/enroll", body, bearer = null)
                    when (status) {
                        200 -> {
                            val json = JSONObject(reply)
                            EnrollResult.Enrolled(
                                ServerConfig(baseUrl, json.getString("device_token"), json.optString("label", label)),
                            )
                        }
                        403, 422 -> EnrollResult.BadCode
                        else -> EnrollResult.ServerError(status)
                    }
                } catch (e: IOException) {
                    EnrollResult.Unreachable
                } catch (e: JSONException) {
                    EnrollResult.ServerError(200)
                }
            }
    }
}
