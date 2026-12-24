package com.cinenova.admin.data.network

import com.cinenova.admin.data.model.CountryStat
import com.cinenova.admin.data.model.FirebaseMetricsState
import com.cinenova.admin.data.storage.StoredFirebaseSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Reads real live telemetry (online users, active today, installs, downloads, country breakdown)
 * from either:
 *  1. Firebase Firestore REST (`analytics/live_summary` document + optional `analytics_countries` collection), OR
 *  2. A custom HTTPS Telemetry JSON endpoint.
 * Never returns fake or hardcoded placeholder numbers.
 */
class FirebaseMetricsClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun fetchLiveMetrics(settings: StoredFirebaseSettings): FirebaseMetricsState =
        withContext(Dispatchers.IO) {
            if (settings.telemetryUrl.startsWith("https://", ignoreCase = true)) {
                return@withContext fetchFromCustomEndpoint(settings.telemetryUrl)
            }
            if (settings.projectId.isBlank() || settings.webApiKey.isBlank()) {
                return@withContext FirebaseMetricsState.NotConfigured
            }
            fetchFromFirestoreRest(settings)
        }

    private fun fetchFromCustomEndpoint(url: String): FirebaseMetricsState {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .get()
                .build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    return@use FirebaseMetricsState.Error("Telemetry HTTP ${res.code}")
                }
                val json = JSONObject(res.body?.string().orEmpty())
                val countries = parseCountriesArray(json.optJSONArray("countries"))
                FirebaseMetricsState.Connected(
                    onlineNow = json.optInt("onlineNow", 0),
                    activeToday = json.optInt("activeToday", 0),
                    totalInstalls = json.optInt("totalInstalls", 0),
                    totalDownloadsStarted = json.optInt("totalDownloadsStarted", 0),
                    totalStreamPlays = json.optInt("totalStreamPlays", 0),
                    updatedAt = json.optString("updatedAt", "Live"),
                    countries = countries.sortedByDescending { it.users }
                )
            }
        }.getOrElse { FirebaseMetricsState.Error(it.message ?: "Unable to load telemetry") }
    }

    private fun fetchFromFirestoreRest(settings: StoredFirebaseSettings): FirebaseMetricsState {
        return runCatching {
            val dbPath = settings.databaseId.ifBlank { "(default)" }
            val docUrl = "https://firestore.googleapis.com/v1/projects/${settings.projectId}" +
                "/databases/$dbPath/documents/analytics/live_summary?key=${settings.webApiKey}"
            val req = Request.Builder().url(docUrl).get().build()
            http.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val hint = if (res.code == 404) {
                        "Document analytics/live_summary not created yet in ${settings.projectId}."
                    } else if (res.code == 403) {
                        "Firestore read denied. Allow admin read or use a telemetry endpoint."
                    } else {
                        "Firestore HTTP ${res.code}"
                    }
                    return@use FirebaseMetricsState.Error(hint)
                }
                val fields = JSONObject(raw).optJSONObject("fields") ?: JSONObject()
                val countries = parseFirestoreCountriesMap(fields.optJSONObject("countries"))
                FirebaseMetricsState.Connected(
                    onlineNow = readFirestoreInt(fields, "onlineNow"),
                    activeToday = readFirestoreInt(fields, "activeToday"),
                    totalInstalls = readFirestoreInt(fields, "totalInstalls"),
                    totalDownloadsStarted = readFirestoreInt(fields, "totalDownloadsStarted"),
                    totalStreamPlays = readFirestoreInt(fields, "totalStreamPlays"),
                    updatedAt = fields.optJSONObject("updatedAt")?.optString("stringValue")
                        ?: fields.optJSONObject("updatedAt")?.optString("timestampValue")
                        ?: "Synced",
                    countries = countries.sortedByDescending { it.users }
                )
            }
        }.getOrElse { FirebaseMetricsState.Error(it.message ?: "Firestore connection failed") }
    }

    private fun readFirestoreInt(fields: JSONObject, key: String): Int {
        val f = fields.optJSONObject(key) ?: return 0
        return f.optString("integerValue", "").toIntOrNull()
            ?: f.optDouble("doubleValue", 0.0).toInt()
    }

    private fun parseCountriesArray(arr: JSONArray?): List<CountryStat> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val code = o.optString("code", "").uppercase().take(2)
                val name = o.optString("name", code).ifBlank { code }
                val users = o.optInt("users", 0)
                if (code.isNotBlank() && users > 0) add(CountryStat(code, name, users))
            }
        }
    }

    private fun parseFirestoreCountriesMap(countryField: JSONObject?): List<CountryStat> {
        val mapFields = countryField?.optJSONObject("mapValue")?.optJSONObject("fields") ?: return emptyList()
        return buildList {
            val keys = mapFields.keys()
            while (keys.hasNext()) {
                val code = keys.next().uppercase().take(2)
                val count = readFirestoreInt(mapFields, code)
                if (count > 0) {
                    add(CountryStat(code = code, name = countryDisplayName(code), users = count))
                }
            }
        }
    }

    private fun countryDisplayName(code: String): String = when (code) {
        "BD" -> "Bangladesh"
        "IN" -> "India"
        "PK" -> "Pakistan"
        "US" -> "United States"
        "SA" -> "Saudi Arabia"
        "AE" -> "UAE"
        "GB" -> "United Kingdom"
        "MY" -> "Malaysia"
        "SG" -> "Singapore"
        "IT" -> "Italy"
        "CA" -> "Canada"
        "QA" -> "Qatar"
        "OM" -> "Oman"
        "KW" -> "Kuwait"
        else -> code
    }
}
