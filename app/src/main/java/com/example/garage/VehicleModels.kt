package com.example.garage

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

enum class VehicleType(
    val displayName: String,
    val shortBadge: String,
    val fullBadge: String,
    val defaultServiceIntervalKm: Int,
    val isOilFree: Boolean
) {
    MOTOR_BENSIN(
        displayName = "Motor Bensin",
        shortBadge = "BENSIN",
        fullBadge = "MOTOR BENSIN",
        defaultServiceIntervalKm = 3000,
        isOilFree = false
    ),
    MOBIL(
        displayName = "Mobil",
        shortBadge = "MOBIL",
        fullBadge = "MOBIL",
        defaultServiceIntervalKm = 10000,
        isOilFree = false
    ),
    LISTRIK_EV(
        displayName = "Listrik EV",
        shortBadge = "EV",
        fullBadge = "LISTRIK EV",
        defaultServiceIntervalKm = 5000,
        isOilFree = true
    );

    companion object {
        fun fromStored(value: String?): VehicleType {
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: MOTOR_BENSIN
        }
    }
}

data class Vehicle(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: VehicleType,
    val plateNumber: String = "",
    val odometerKm: Int = 0,
    val serviceIntervalKm: Int = type.defaultServiceIntervalKm,
    val lastServiceOdometerKm: Int = 0,
    val taxDueDateMillis: Long? = null,
    val notes: String = ""
)

data class ServiceRecord(
    val id: String = UUID.randomUUID().toString(),
    val vehicleId: String,
    val dateMillis: Long = System.currentTimeMillis(),
    val odometerKm: Int,
    val title: String,
    val isOilOrRoutineService: Boolean = true,
    val costRupiah: Long = 0L,
    val workshopName: String = "",
    val notes: String = ""
)

data class GarageState(
    val vehicles: List<Vehicle> = emptyList(),
    val serviceRecords: List<ServiceRecord> = emptyList(),
    val activeVehicleId: String? = null
) {
    val activeVehicle: Vehicle?
        get() = vehicles.firstOrNull { it.id == activeVehicleId } ?: vehicles.firstOrNull()

    val recordsForActiveVehicle: List<ServiceRecord>
        get() {
            val activeId = activeVehicle?.id ?: return emptyList()
            return serviceRecords
                .filter { it.vehicleId == activeId }
                .sortedWith(compareByDescending<ServiceRecord> { it.dateMillis }.thenByDescending { it.odometerKm })
        }

    fun recordsForVehicle(vehicleId: String): List<ServiceRecord> {
        return serviceRecords
            .filter { it.vehicleId == vehicleId }
            .sortedWith(compareByDescending<ServiceRecord> { it.dateMillis }.thenByDescending { it.odometerKm })
    }
}

enum class HealthStatus(val label: String) {
    SEHAT("SEHAT"),
    SEGERA_SERVIS("SEGERA SERVIS"),
    GANTI_SEKARANG("GANTI SEKARANG")
}

data class MaintenanceHealth(
    val usedKm: Int,
    val remainingKm: Int,
    val intervalKm: Int,
    val healthPercent: Int,
    val status: HealthStatus
)

enum class TaxAlertLevel {
    BELUM_DIISI,
    AMAN,
    MENDEKATI,
    LEWAT_JATUH_TEMPO
}

data class TaxStatusInfo(
    val level: TaxAlertLevel,
    val label: String,
    val dateLabel: String,
    val daysRemaining: Long?
)

object GarageCalculations {

    fun calculateMaintenanceHealth(vehicle: Vehicle): MaintenanceHealth {
        val safeInterval = max(1, vehicle.serviceIntervalKm)
        val usedKm = max(0, vehicle.odometerKm - vehicle.lastServiceOdometerKm)
        val remainingKm = max(0, safeInterval - usedKm)
        val healthPercent = ((remainingKm.toFloat() / safeInterval.toFloat()) * 100f)
            .roundToInt()
            .coerceIn(0, 100)

        val status = when {
            healthPercent >= 40 -> HealthStatus.SEHAT
            healthPercent >= 15 -> HealthStatus.SEGERA_SERVIS
            else -> HealthStatus.GANTI_SEKARANG
        }

        return MaintenanceHealth(
            usedKm = usedKm,
            remainingKm = remainingKm,
            intervalKm = safeInterval,
            healthPercent = healthPercent,
            status = status
        )
    }

    fun calculateTaxStatus(
        dueDateMillis: Long?,
        nowMillis: Long = System.currentTimeMillis()
    ): TaxStatusInfo {
        if (dueDateMillis == null || dueDateMillis <= 0L) {
            return TaxStatusInfo(
                level = TaxAlertLevel.BELUM_DIISI,
                label = "Belum Diisi",
                dateLabel = "-",
                daysRemaining = null
            )
        }

        val todayStart = startOfDayMillis(nowMillis)
        val dueStart = startOfDayMillis(dueDateMillis)
        val daysRemaining = (dueStart - todayStart) / 86_400_000L
        val formattedDate = formatDateId(dueDateMillis)

        return when {
            daysRemaining < 0L -> TaxStatusInfo(
                level = TaxAlertLevel.LEWAT_JATUH_TEMPO,
                label = "Lewat ${-daysRemaining} hari",
                dateLabel = formattedDate,
                daysRemaining = daysRemaining
            )

            daysRemaining == 0L -> TaxStatusInfo(
                level = TaxAlertLevel.MENDEKATI,
                label = "Jatuh tempo hari ini",
                dateLabel = formattedDate,
                daysRemaining = 0L
            )

            daysRemaining <= 30L -> TaxStatusInfo(
                level = TaxAlertLevel.MENDEKATI,
                label = "$daysRemaining hari lagi",
                dateLabel = formattedDate,
                daysRemaining = daysRemaining
            )

            else -> TaxStatusInfo(
                level = TaxAlertLevel.AMAN,
                label = "Aman ($daysRemaining hari lagi)",
                dateLabel = formattedDate,
                daysRemaining = daysRemaining
            )
        }
    }

    private fun startOfDayMillis(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private val dotSymbols = DecimalFormatSymbols(Locale("id", "ID")).apply {
        groupingSeparator = '.'
        decimalSeparator = ','
    }

    fun formatNumberId(value: Long): String {
        return DecimalFormat("#,###", dotSymbols).format(value)
    }

    fun formatKm(km: Int): String = "${formatNumberId(km.coerceAtLeast(0).toLong())} km"

    fun formatRupiah(amount: Long): String = "Rp ${formatNumberId(amount.coerceAtLeast(0L))}"

    fun formatDateId(millis: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))
        return sdf.format(Date(millis))
    }
}
