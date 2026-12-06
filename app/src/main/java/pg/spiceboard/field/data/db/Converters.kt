package pg.spiceboard.field.data.db

import androidx.room.TypeConverter
import pg.spiceboard.field.domain.GeoPoint

/** Enums need no converter: Room stores them by name. */
class Converters {
    // Values in these lists are file names (uuid.jpg) or enum codes, which never contain '|'.
    @TypeConverter
    fun stringListToDb(value: List<String>): String = value.joinToString(SEPARATOR)

    @TypeConverter
    fun stringListFromDb(value: String?): List<String> =
        if (value.isNullOrEmpty()) emptyList() else value.split(SEPARATOR)

    @TypeConverter
    fun geoListToDb(value: List<GeoPoint>): String = GeoPoint.encode(value)

    @TypeConverter
    fun geoListFromDb(value: String?): List<GeoPoint> = GeoPoint.decode(value)

    private companion object {
        const val SEPARATOR = "|"
    }
}
