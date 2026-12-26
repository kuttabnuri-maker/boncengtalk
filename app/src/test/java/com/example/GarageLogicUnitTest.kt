package com.example

import com.example.garage.GarageCalculations
import com.example.garage.HealthStatus
import com.example.garage.TaxAlertLevel
import com.example.garage.Vehicle
import com.example.garage.VehicleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class GarageLogicUnitTest {

    @Test
    fun health_sehat_whenRemainingAtOrAbove40Percent() {
        val vehicle = Vehicle(
            name = "NMAX Turbo",
            type = VehicleType.MOTOR_BENSIN,
            odometerKm = 60_500,
            serviceIntervalKm = 3_000,
            lastServiceOdometerKm = 60_000
        )

        val health = GarageCalculations.calculateMaintenanceHealth(vehicle)

        assertEquals(500, health.usedKm)
        assertEquals(2_500, health.remainingKm)
        assertEquals(83, health.healthPercent)
        assertEquals(HealthStatus.SEHAT, health.status)
    }

    @Test
    fun health_segeraServis_between15And39Percent() {
        val vehicle = Vehicle(
            name = "Innova Zenix",
            type = VehicleType.MOBIL,
            odometerKm = 27_500,
            serviceIntervalKm = 10_000,
            lastServiceOdometerKm = 20_000
        )

        val health = GarageCalculations.calculateMaintenanceHealth(vehicle)

        assertEquals(7_500, health.usedKm)
        assertEquals(2_500, health.remainingKm)
        assertEquals(25, health.healthPercent)
        assertEquals(HealthStatus.SEGERA_SERVIS, health.status)
    }

    @Test
    fun health_gantiSekarang_below15PercentAndClampsAtZeroWhenOverdue() {
        val overdueVehicle = Vehicle(
            name = "Vario 160",
            type = VehicleType.MOTOR_BENSIN,
            odometerKm = 15_400,
            serviceIntervalKm = 3_000,
            lastServiceOdometerKm = 12_000
        )

        val health = GarageCalculations.calculateMaintenanceHealth(overdueVehicle)

        assertEquals(3_400, health.usedKm)
        assertEquals(0, health.remainingKm)
        assertEquals(0, health.healthPercent)
        assertEquals(HealthStatus.GANTI_SEKARANG, health.status)
    }

    @Test
    fun health_handlesOdometerLowerThanLastServiceSafely() {
        val vehicle = Vehicle(
            name = "Beat Street",
            type = VehicleType.MOTOR_BENSIN,
            odometerKm = 1_000,
            serviceIntervalKm = 3_000,
            lastServiceOdometerKm = 2_000
        )

        val health = GarageCalculations.calculateMaintenanceHealth(vehicle)

        assertEquals(0, health.usedKm)
        assertEquals(3_000, health.remainingKm)
        assertEquals(100, health.healthPercent)
        assertEquals(HealthStatus.SEHAT, health.status)
    }

    @Test
    fun vehicleType_evIsOilFreeAndDefaultsTo5000Km() {
        assertTrue(VehicleType.LISTRIK_EV.isOilFree)
        assertEquals(5_000, VehicleType.LISTRIK_EV.defaultServiceIntervalKm)
        assertFalse(VehicleType.MOTOR_BENSIN.isOilFree)
        assertEquals(3_000, VehicleType.MOTOR_BENSIN.defaultServiceIntervalKm)
        assertFalse(VehicleType.MOBIL.isOilFree)
        assertEquals(10_000, VehicleType.MOBIL.defaultServiceIntervalKm)
    }

    @Test
    fun taxStatus_classifiesUnsetOverdueSoonAndSafe() {
        val base = Calendar.getInstance().apply {
            set(2026, Calendar.JUNE, 15, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val dayMs = 86_400_000L

        assertEquals(TaxAlertLevel.BELUM_DIISI, GarageCalculations.calculateTaxStatus(null, base).level)
        assertEquals(
            TaxAlertLevel.LEWAT_JATUH_TEMPO,
            GarageCalculations.calculateTaxStatus(base - 3 * dayMs, base).level
        )
        assertEquals(
            TaxAlertLevel.MENDEKATI,
            GarageCalculations.calculateTaxStatus(base, base).level
        )
        assertEquals(
            TaxAlertLevel.MENDEKATI,
            GarageCalculations.calculateTaxStatus(base + 15 * dayMs, base).level
        )
        assertEquals(
            TaxAlertLevel.AMAN,
            GarageCalculations.calculateTaxStatus(base + 60 * dayMs, base).level
        )
    }

    @Test
    fun indonesianFormatters_useDotGrouping() {
        assertEquals("60.125 km", GarageCalculations.formatKm(60_125))
        assertEquals("Rp 85.000", GarageCalculations.formatRupiah(85_000L))
        assertEquals("0 km", GarageCalculations.formatKm(-10))
        assertEquals("Rp 0", GarageCalculations.formatRupiah(-500L))
    }
}
