package pg.spiceboard.field.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val dateTimeFormat = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)

fun formatDate(epochMillis: Long): String =
    dateFormat.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))

fun formatDateTime(epochMillis: Long): String =
    dateTimeFormat.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))

fun formatCoord(value: Double): String = String.format(Locale.ROOT, "%.6f", value)

fun formatKg(kg: Double): String =
    if (kg == kg.roundToInt().toDouble()) "${kg.roundToInt()} kg" else String.format(Locale.ROOT, "%.2f kg", kg)

fun formatHa(ha: Double): String = String.format(Locale.ROOT, "%.3f ha", ha)

/*
 * Material's DatePicker works in UTC midnights. Records store a real instant in local time,
 * so convert both ways; otherwise a visit at 7 am in Wewak (UTC+10) shows as "yesterday".
 */
fun localMillisToPickerUtc(epochMillis: Long): Long =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun pickerUtcToLocalNoon(utcMillis: Long): Long =
    Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
        .atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

fun todayPickerUtc(): Long = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun currentYear(): Int = LocalDate.now().year
