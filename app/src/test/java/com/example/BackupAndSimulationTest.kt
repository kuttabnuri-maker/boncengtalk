package com.example

import com.example.backup.BackupManager
import com.example.backup.RestoreMode
import com.example.cockpit.RiderSimulationController
import com.example.cockpit.RideHistoryStore
import com.example.garage.GarageRepository
import com.example.network.AudioOutputMode
import com.example.network.TalkMode
import com.example.service.StoredIntercomSettings
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
class BackupAndSimulationTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun backupFileName_matchesExpectedPattern() {
        val name = BackupManager.buildDefaultBackupFileName(1_700_000_000_000L)
        assertTrue(name.matches(Regex("^boncengtalk-backup-\\d{8}\\.json$")))
    }

    @Test
    fun backupExportAndValidate_roundTripCountsAndSchema() {
        val filesDir = tempDir.newFolder("export_test")
        writeSampleLocalData(filesDir)

        val settings = StoredIntercomSettings(
            riderName = "Raka",
            voxThreshold = 0.25f,
            talkMode = TalkMode.PUSH_TO_TALK,
            audioOutputMode = AudioOutputMode.AUTO_BLUETOOTH,
            rogerBeepEnabled = false,
            volumeDownPttEnabled = true,
            autoDuckingEnabled = true
        )

        val json = BackupManager.buildBackupJsonString(filesDir, settings, nowMillis = 1_735_000_000_000L)
        val previewResult = BackupManager.parseAndValidate(json)
        assertTrue(previewResult.isSuccess)
        val preview = previewResult.getOrThrow()

        assertEquals(BackupManager.SCHEMA_VERSION, preview.schemaVersion)
        assertEquals(1_735_000_000_000L, preview.exportedAtMillis)
        assertEquals(2, preview.vehicleCount)
        assertEquals(1, preview.serviceRecordCount)
        assertEquals(1, preview.rideCount)
    }

    @Test
    fun parseAndValidate_rejectsInvalidAndCorruptedJson() {
        assertTrue(BackupManager.parseAndValidate("").isFailure)
        assertTrue(BackupManager.parseAndValidate("{not valid json").isFailure)
        assertTrue(BackupManager.parseAndValidate("""{"schemaVersion": 0, "garage": {}}""").isFailure)
        assertTrue(BackupManager.parseAndValidate("""{"schemaVersion": 1}""").isFailure)
    }

    @Test
    fun applyRestoreToFiles_mergeSkipsDuplicatesAndAddsNewRecords() {
        val filesDir = tempDir.newFolder("merge_test")
        writeSampleLocalData(filesDir)

        val incomingJson = JSONObject().apply {
            put("schemaVersion", 1)
            put("exportedAtMillis", 1_735_100_000_000L)
            put("settings", JSONObject().apply {
                put("riderName", "Bima")
                put("audioOutputMode", AudioOutputMode.PHONE_SPEAKER.name)
                put("voxThreshold", 0.32)
                put("talkMode", TalkMode.PTT_TOGGLE.name)
                put("rogerBeepEnabled", true)
                put("volumeDownPttEnabled", false)
                put("autoDuckingEnabled", false)
            })
            put("garage", JSONObject().apply {
                put("activeVehicleId", "v3")
                put("vehicles", JSONArray().apply {
                    put(JSONObject().put("id", "v1").put("name", "Duplicate Motor"))
                    put(JSONObject().put("id", "v3").put("name", "ADV 160"))
                })
                put("serviceRecords", JSONArray().apply {
                    put(JSONObject().put("id", "s1").put("title", "Duplicate Servis"))
                    put(JSONObject().put("id", "s2").put("title", "Ganti Vanbelt"))
                })
            })
            put("rides", JSONObject().apply {
                put("rides", JSONArray().apply {
                    put(JSONObject().put("id", "r1").put("title", "Duplicate Ride"))
                    put(JSONObject().put("id", "r2").put("title", "Touring Pangandaran"))
                })
            })
        }.toString()

        val fallback = StoredIntercomSettings(riderName = "Fallback")
        val summary = BackupManager.applyRestoreToFiles(filesDir, incomingJson, RestoreMode.MERGE, fallback)

        assertEquals(RestoreMode.MERGE, summary.mode)
        assertEquals(1, summary.addedVehicles)
        assertEquals(3, summary.totalVehicles)
        assertEquals(1, summary.addedServiceRecords)
        assertEquals(2, summary.totalServiceRecords)
        assertEquals(1, summary.addedRides)
        assertEquals(2, summary.totalRides)
        assertEquals("Bima", summary.restoredSettings.riderName)
        assertEquals(AudioOutputMode.PHONE_SPEAKER, summary.restoredSettings.audioOutputMode)
        assertEquals(TalkMode.PTT_TOGGLE, summary.restoredSettings.talkMode)
        assertFalse(summary.restoredSettings.autoDuckingEnabled)
    }

    @Test
    fun applyRestoreToFiles_overwriteReplacesExistingDataAtomically() {
        val filesDir = tempDir.newFolder("overwrite_test")
        writeSampleLocalData(filesDir)

        val incomingJson = JSONObject().apply {
            put("schemaVersion", 1)
            put("settings", JSONObject().put("riderName", "Sari"))
            put("garage", JSONObject().apply {
                put("activeVehicleId", "v9")
                put("vehicles", JSONArray().put(JSONObject().put("id", "v9").put("name", "PCX 160")))
                put("serviceRecords", JSONArray())
            })
            put("rides", JSONObject().put("rides", JSONArray()))
        }.toString()

        val fallback = StoredIntercomSettings(riderName = "Fallback")
        val summary = BackupManager.applyRestoreToFiles(filesDir, incomingJson, RestoreMode.OVERWRITE, fallback)

        assertEquals(RestoreMode.OVERWRITE, summary.mode)
        assertEquals(1, summary.totalVehicles)
        assertEquals(0, summary.totalServiceRecords)
        assertEquals(0, summary.totalRides)

        val persistedGarage = JSONObject(java.io.File(filesDir, GarageRepository.FILE_NAME).readText())
        assertEquals("v9", persistedGarage.optString("activeVehicleId"))
        assertEquals(1, persistedGarage.getJSONArray("vehicles").length())
    }

    @Test
    fun riderSimulationBuildFrame_returnsExpectedDistancesAndSosFlag() {
        val centerLat = RiderSimulationController.DEFAULT_CENTER_LAT
        val centerLng = RiderSimulationController.DEFAULT_CENTER_LNG

        val normalFrame = RiderSimulationController.buildFrame(
            centerLat = centerLat,
            centerLng = centerLng,
            tick = 1,
            budiSosActive = false
        )
        val budi = normalFrame[RiderSimulationController.SIM_BUDI_ID]!!
        val siti = normalFrame[RiderSimulationController.SIM_SITI_ID]!!

        assertEquals("Budi (Sim)", budi.name)
        assertEquals("Siti (Sim)", siti.name)
        assertFalse(budi.isSos)
        assertFalse(siti.isSos)

        val budiDist = haversineMeters(centerLat, centerLng, budi.lat, budi.lng)
        val sitiDist = haversineMeters(centerLat, centerLng, siti.lat, siti.lng)
        assertTrue("Expected Budi ~35m, got $budiDist", budiDist in 30.0..40.0)
        assertTrue("Expected Siti ~120m, got $sitiDist", sitiDist in 112.0..128.0)

        val sosFrame = RiderSimulationController.buildFrame(
            centerLat = centerLat,
            centerLng = centerLng,
            tick = 2,
            budiSosActive = true
        )
        assertTrue(sosFrame[RiderSimulationController.SIM_BUDI_ID]!!.isSos)
        assertFalse(sosFrame[RiderSimulationController.SIM_SITI_ID]!!.isSos)
    }

    private fun writeSampleLocalData(filesDir: java.io.File) {
        val garage = JSONObject().apply {
            put("activeVehicleId", "v1")
            put("vehicles", JSONArray().apply {
                put(JSONObject().put("id", "v1").put("name", "NMAX Turbo"))
                put(JSONObject().put("id", "v2").put("name", "XMAX 250"))
            })
            put("serviceRecords", JSONArray().apply {
                put(JSONObject().put("id", "s1").put("title", "Ganti Oli"))
            })
        }
        val rides = JSONObject().apply {
            put("rides", JSONArray().apply {
                put(JSONObject().put("id", "r1").put("title", "Lembang Loop"))
            })
        }
        java.io.File(filesDir, GarageRepository.FILE_NAME).writeText(garage.toString())
        java.io.File(filesDir, RideHistoryStore.FILE_NAME).writeText(rides.toString())
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return r * 2 * atan2(sqrt(a), sqrt(1 - a))
    }
}
