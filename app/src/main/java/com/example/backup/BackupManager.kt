package com.example.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.cockpit.RideHistoryStore
import com.example.garage.GarageRepository
import com.example.network.AudioOutputMode
import com.example.network.TalkMode
import com.example.service.IntercomPreferences
import com.example.service.StoredIntercomSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class RestoreMode {
    MERGE,
    OVERWRITE
}

data class BackupPreview(
    val schemaVersion: Int,
    val exportedAtMillis: Long,
    val vehicleCount: Int,
    val serviceRecordCount: Int,
    val rideCount: Int,
    val rawRootJson: String
)

data class RestoreSummary(
    val mode: RestoreMode,
    val restoredSettings: StoredIntercomSettings,
    val addedVehicles: Int,
    val addedServiceRecords: Int,
    val addedRides: Int,
    val totalVehicles: Int,
    val totalServiceRecords: Int,
    val totalRides: Int
)

/**
 * Offline JSON Backup & Restore manager using Android Storage Access Framework (SAF)
 * and built-in `org.json` on `Dispatchers.IO` — zero storage permissions required.
 *
 * File layout:
 * {
 *   "schemaVersion": 1,
 *   "exportedAtMillis": <long>,
 *   "settings": { ... },
 *   "garage": { "activeVehicleId": ..., "vehicles": [...], "serviceRecords": [...] },
 *   "rides": { "rides": [...] }
 * }
 */
object BackupManager {

    private const val TAG = "BoncengBackupMgr"
    const val SCHEMA_VERSION = 1

    fun buildDefaultBackupFileName(nowMillis: Long = System.currentTimeMillis()): String {
        val dateStr = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(nowMillis))
        return "boncengtalk-backup-$dateStr.json"
    }

    suspend fun exportToUri(
        context: Context,
        uri: Uri,
        settings: StoredIntercomSettings
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val json = buildBackupJsonString(context.filesDir, settings)
            val outputStream = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Tidak dapat membuka file tujuan untuk menyimpan cadangan.")
            outputStream.use { stream ->
                stream.write(json.toByteArray(Charsets.UTF_8))
                stream.flush()
            }
            "Cadangan berhasil disimpan (${formatBytes(json.toByteArray(Charsets.UTF_8).size)})."
        }.onFailure { err ->
            Log.e(TAG, "Backup export failed: ${err.message}", err)
        }
    }

    fun buildBackupJsonString(
        filesDir: File,
        settings: StoredIntercomSettings,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val settingsJson = JSONObject().apply {
            put("riderName", settings.riderName)
            put("audioOutputMode", settings.audioOutputMode.name)
            put("voxThreshold", settings.voxThreshold.toDouble())
            put("talkMode", settings.talkMode.name)
            put("rogerBeepEnabled", settings.rogerBeepEnabled)
            put("volumeDownPttEnabled", settings.volumeDownPttEnabled)
            put("autoDuckingEnabled", settings.autoDuckingEnabled)
        }

        val garageObj = readJsonObjectOrEmpty(File(filesDir, GarageRepository.FILE_NAME)).apply {
            if (!has("vehicles")) put("vehicles", JSONArray())
            if (!has("serviceRecords")) put("serviceRecords", JSONArray())
        }

        val ridesObj = readJsonObjectOrEmpty(File(filesDir, RideHistoryStore.FILE_NAME)).apply {
            if (!has("rides")) put("rides", JSONArray())
        }

        val root = JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAtMillis", nowMillis)
            put("settings", settingsJson)
            put("garage", garageObj)
            put("rides", ridesObj)
        }
        return root.toString(2)
    }

    suspend fun readAndValidateFromUri(
        context: Context,
        uri: Uri
    ): Result<BackupPreview> = withContext(Dispatchers.IO) {
        runCatching {
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("File cadangan tidak dapat dibuka.")
            val raw = inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            parseAndValidate(raw).getOrThrow()
        }
    }

    fun parseAndValidate(rawJson: String): Result<BackupPreview> {
        return runCatching {
            if (rawJson.isBlank()) {
                throw IllegalArgumentException("File cadangan kosong.")
            }
            val root = JSONObject(rawJson)
            val version = root.optInt("schemaVersion", -1)
            if (version <= 0) {
                throw IllegalArgumentException("Format cadangan BoncengTalk tidak dikenali (schemaVersion tidak valid).")
            }
            if (!root.has("garage") && !root.has("rides") && !root.has("settings")) {
                throw IllegalArgumentException("File JSON tidak berisi data BoncengTalk yang valid.")
            }

            val exportedAt = root.optLong("exportedAtMillis", 0L)
            val garageObj = extractGarageObject(root)
            val ridesArray = extractRidesArray(root)

            val vehiclesCount = garageObj.optJSONArray("vehicles")?.length() ?: 0
            val recordsCount = garageObj.optJSONArray("serviceRecords")?.length() ?: 0
            val ridesCount = ridesArray.length()

            BackupPreview(
                schemaVersion = version,
                exportedAtMillis = exportedAt,
                vehicleCount = vehiclesCount,
                serviceRecordCount = recordsCount,
                rideCount = ridesCount,
                rawRootJson = root.toString()
            )
        }.recoverCatching { err ->
            val msg = err.message?.takeIf { it.isNotBlank() }
                ?: "File JSON rusak atau tidak sesuai format BoncengTalk."
            throw IllegalArgumentException(msg, err)
        }
    }

    suspend fun restoreBackup(
        context: Context,
        preview: BackupPreview,
        mode: RestoreMode,
        fallbackSettings: StoredIntercomSettings
    ): Result<RestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val summary = applyRestoreToFiles(
                filesDir = context.filesDir,
                rawRootJson = preview.rawRootJson,
                mode = mode,
                fallbackSettings = fallbackSettings
            )

            // Persist restored settings cleanly
            val prefs = IntercomPreferences(context)
            prefs.saveRiderName(summary.restoredSettings.riderName)
            prefs.saveAudioOutputMode(summary.restoredSettings.audioOutputMode)
            prefs.saveVoxThreshold(summary.restoredSettings.voxThreshold)
            prefs.saveTalkMode(summary.restoredSettings.talkMode)
            prefs.saveRogerBeepEnabled(summary.restoredSettings.rogerBeepEnabled)
            prefs.saveVolumeDownPttEnabled(summary.restoredSettings.volumeDownPttEnabled)
            prefs.saveAutoDuckingEnabled(summary.restoredSettings.autoDuckingEnabled)

            // Reload live singleton stores so UI reflects changes immediately with zero restart
            GarageRepository.getInstance(context).reload()
            RideHistoryStore.getInstance(context).reload()

            summary
        }.onFailure { err ->
            Log.e(TAG, "Backup restore failed: ${err.message}", err)
        }
    }

    fun applyRestoreToFiles(
        filesDir: File,
        rawRootJson: String,
        mode: RestoreMode,
        fallbackSettings: StoredIntercomSettings
    ): RestoreSummary {
        val root = JSONObject(rawRootJson)
        val restoredSettings = parseSettingsSafely(root.optJSONObject("settings"), fallbackSettings)

        val incomingGarage = extractGarageObject(root)
        val incomingVehicles = incomingGarage.optJSONArray("vehicles") ?: JSONArray()
        val incomingRecords = incomingGarage.optJSONArray("serviceRecords") ?: JSONArray()
        val incomingRides = extractRidesArray(root)

        val garageFile = File(filesDir, GarageRepository.FILE_NAME)
        val ridesFile = File(filesDir, RideHistoryStore.FILE_NAME)

        val (finalGarageObj, addedVehicles, addedRecords) = if (mode == RestoreMode.OVERWRITE) {
            val sanitizedGarage = JSONObject().apply {
                val activeId = incomingGarage.optString("activeVehicleId")
                    .takeIf { it.isNotBlank() && it != "null" }
                if (activeId != null) put("activeVehicleId", activeId) else put("activeVehicleId", JSONObject.NULL)
                put("vehicles", incomingVehicles)
                put("serviceRecords", incomingRecords)
            }
            Triple(sanitizedGarage, incomingVehicles.length(), incomingRecords.length())
        } else {
            val currentGarage = readJsonObjectOrEmpty(garageFile)
            val currentVehicles = currentGarage.optJSONArray("vehicles") ?: JSONArray()
            val currentRecords = currentGarage.optJSONArray("serviceRecords") ?: JSONArray()

            val (mergedVehicles, newVehicleCount) = mergeJsonArraysById(currentVehicles, incomingVehicles)
            val (mergedRecords, newRecordCount) = mergeJsonArraysById(currentRecords, incomingRecords)

            val resolvedActiveId = currentGarage.optString("activeVehicleId")
                .takeIf { it.isNotBlank() && it != "null" }
                ?: incomingGarage.optString("activeVehicleId")
                    .takeIf { it.isNotBlank() && it != "null" }

            val mergedGarage = JSONObject().apply {
                if (resolvedActiveId != null) {
                    put("activeVehicleId", resolvedActiveId)
                } else {
                    put("activeVehicleId", JSONObject.NULL)
                }
                put("vehicles", mergedVehicles)
                put("serviceRecords", mergedRecords)
            }
            Triple(mergedGarage, newVehicleCount, newRecordCount)
        }

        val (finalRidesArray, addedRides) = if (mode == RestoreMode.OVERWRITE) {
            incomingRides to incomingRides.length()
        } else {
            val currentRidesObj = readJsonObjectOrEmpty(ridesFile)
            val currentRides = currentRidesObj.optJSONArray("rides") ?: JSONArray()
            mergeJsonArraysById(currentRides, incomingRides)
        }

        val finalRidesObj = JSONObject().put("rides", finalRidesArray)

        // Write atomically via temp file + rename to protect against corruption
        writeTextAtomically(garageFile, finalGarageObj.toString(2))
        writeTextAtomically(ridesFile, finalRidesObj.toString())

        return RestoreSummary(
            mode = mode,
            restoredSettings = restoredSettings,
            addedVehicles = addedVehicles,
            addedServiceRecords = addedRecords,
            addedRides = addedRides,
            totalVehicles = finalGarageObj.optJSONArray("vehicles")?.length() ?: 0,
            totalServiceRecords = finalGarageObj.optJSONArray("serviceRecords")?.length() ?: 0,
            totalRides = finalRidesArray.length()
        )
    }

    private fun parseSettingsSafely(
        obj: JSONObject?,
        fallback: StoredIntercomSettings
    ): StoredIntercomSettings {
        if (obj == null) return fallback
        val riderName = obj.optString("riderName")
            .trim()
            .take(24)
            .ifBlank { fallback.riderName }
        val audioMode = runCatching {
            val raw = obj.optString("audioOutputMode")
            if (raw.isNotBlank()) AudioOutputMode.valueOf(raw) else fallback.audioOutputMode
        }.getOrDefault(fallback.audioOutputMode)
        val talkMode = runCatching {
            val raw = obj.optString("talkMode")
            if (raw.isNotBlank()) TalkMode.valueOf(raw) else fallback.talkMode
        }.getOrDefault(fallback.talkMode)
        val vox = if (obj.has("voxThreshold") && !obj.isNull("voxThreshold")) {
            obj.optDouble("voxThreshold", fallback.voxThreshold.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            fallback.voxThreshold
        }
        return StoredIntercomSettings(
            riderName = riderName,
            audioOutputMode = audioMode,
            voxThreshold = vox,
            talkMode = talkMode,
            rogerBeepEnabled = obj.optBoolean("rogerBeepEnabled", fallback.rogerBeepEnabled),
            volumeDownPttEnabled = obj.optBoolean("volumeDownPttEnabled", fallback.volumeDownPttEnabled),
            autoDuckingEnabled = obj.optBoolean("autoDuckingEnabled", fallback.autoDuckingEnabled)
        )
    }

    private fun extractGarageObject(root: JSONObject): JSONObject {
        val obj = root.optJSONObject("garage")
        if (obj != null) return obj
        val arr = root.optJSONArray("garage")
        if (arr != null) {
            return JSONObject()
                .put("vehicles", arr)
                .put("serviceRecords", JSONArray())
        }
        return JSONObject()
            .put("vehicles", JSONArray())
            .put("serviceRecords", JSONArray())
    }

    private fun extractRidesArray(root: JSONObject): JSONArray {
        val ridesObj = root.optJSONObject("rides")
        if (ridesObj != null) {
            return ridesObj.optJSONArray("rides") ?: JSONArray()
        }
        return root.optJSONArray("rides") ?: JSONArray()
    }

    private fun mergeJsonArraysById(existing: JSONArray, incoming: JSONArray): Pair<JSONArray, Int> {
        val result = JSONArray()
        val seenIds = HashSet<String>()
        for (i in 0 until existing.length()) {
            val obj = existing.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            if (id.isNotEmpty()) seenIds.add(id)
            result.put(obj)
        }
        var addedCount = 0
        for (i in 0 until incoming.length()) {
            val obj = incoming.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            if (id.isEmpty() || seenIds.add(id)) {
                result.put(obj)
                addedCount++
            }
        }
        return result to addedCount
    }

    private fun readJsonObjectOrEmpty(file: File): JSONObject {
        if (!file.exists()) return JSONObject()
        return runCatching {
            val text = file.readText(Charsets.UTF_8)
            if (text.isBlank()) JSONObject() else JSONObject(text)
        }.getOrElse { JSONObject() }
    }

    private fun writeTextAtomically(target: File, content: String) {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun formatBytes(bytes: Int): String = when {
        bytes < 1024 -> "$bytes B"
        else -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
    }
}
