package org.ermaster2.dialect

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import org.ermaster2.model.tr

/**
 * Neutral kinds of column types, through which a model is saved for another database: each configuration maps its
 * types to a kind ([DialectConfig.PortableRules.from]) and every kind back to a type of its own ([DialectConfig.PortableRules.to]).
 */
@Serializable
enum class PortableKind(val id: String) {
    @SerialName("int16") INT16("int16"),
    @SerialName("int32") INT32("int32"),
    @SerialName("int64") INT64("int64"),
    @SerialName("decimal") DECIMAL("decimal"),
    @SerialName("float32") FLOAT32("float32"),
    @SerialName("float64") FLOAT64("float64"),
    @SerialName("boolean") BOOLEAN("boolean"),
    @SerialName("char") CHAR("char"),
    @SerialName("varchar") VARCHAR("varchar"),
    @SerialName("text") TEXT("text"),
    @SerialName("binary") BINARY("binary"),
    @SerialName("varbinary") VARBINARY("varbinary"),
    @SerialName("blob") BLOB("blob"),
    @SerialName("date") DATE("date"),
    @SerialName("time") TIME("time"),
    @SerialName("timestamp") TIMESTAMP("timestamp"),
    @SerialName("timestamptz") TIMESTAMPTZ("timestamptz"),
    @SerialName("interval") INTERVAL("interval"),
    @SerialName("uuid") UUID("uuid"),
    @SerialName("json") JSON("json"),
    @SerialName("xml") XML("xml"),

    /** Only as a target: an array type, for databases without arrays. */
    @SerialName("array") ARRAY("array"),
}

/** What a translation of a type loses. */
@Serializable
enum class TypeLoss {
    @SerialName("timeZone") TIME_ZONE,
    @SerialName("text") TEXT,
    @SerialName("jsonValidation") JSON_VALIDATION,
    @SerialName("arrayAsJson") ARRAY_AS_JSON,
    @SerialName("arrayAsText") ARRAY_AS_TEXT,
    @SerialName("utcUntil2038") UTC_UNTIL_2038,
    @SerialName("binaryUuid") BINARY_UUID,
    @SerialName("length") LENGTH,
    /** An interval of days to seconds: no months or years (H2). */
    @SerialName("intervalDayToSecond") INTERVAL_DAY_TO_SECOND,
    /** An interval of years and months: no days or times (H2). */
    @SerialName("intervalYearToMonth") INTERVAL_YEAR_TO_MONTH,
    /** A time of day stored as a time span since midnight (Oracle has no time type). */
    @SerialName("timeAsInterval") TIME_AS_INTERVAL,

    /** An integer without its wider kind: large values no longer fit (`int unsigned` → `integer`). */
    RANGE;

    /** Short explanation for the report. */
    val message: String
        get() = when (this) {
            TIME_ZONE -> tr("die Zeitzone wird nicht gespeichert", "the time zone is not stored")
            TEXT -> tr("als Text gespeichert, ohne Prüfung des Formats", "stored as text, the format is not checked")
            JSON_VALIDATION -> tr("als Text gespeichert, gültiges JSON wird nicht geprüft", "stored as text, valid JSON is not checked")
            ARRAY_AS_JSON -> tr("das Array wird als JSON gespeichert", "the array is stored as JSON")
            ARRAY_AS_TEXT -> tr("das Array wird als Text gespeichert", "the array is stored as text")
            UTC_UNTIL_2038 -> tr("in UTC umgerechnet, nur Zeitpunkte bis 2038", "converted to UTC, only points in time up to 2038")
            BINARY_UUID -> tr("16 Byte, in SQL nicht lesbar", "16 bytes, not readable in SQL")
            LENGTH -> tr("die Länge ist begrenzt, längere Werte passen nicht", "the length is limited, longer values do not fit")
            INTERVAL_DAY_TO_SECOND -> tr("nur Tage bis Sekunden, keine Monate und Jahre", "days to seconds only, no months or years")
            INTERVAL_YEAR_TO_MONTH -> tr("nur Jahre und Monate, keine Tage und Uhrzeiten", "years and months only, no days or times")
            TIME_AS_INTERVAL -> tr("als Zeitspanne seit Mitternacht gespeichert", "stored as a time span since midnight")
            RANGE -> tr("große Werte passen nicht mehr", "large values no longer fit")
        }
}

/**
 * A column type in neutral terms: [kind], the modifier of the source type (e.g. `20` or `10, 2`), whether it is an
 * array, and what the source type has that the kind does not ([loss], e.g. the time zone of `timetz`).
 */
data class PortableType(val kind: PortableKind, val arguments: List<String>? = null, val array: Boolean = false, val loss: TypeLoss? = null)

/** A type of the target database for a [PortableType]; [loss] says what the translation loses, `null` = nothing. */
data class TargetType(val type: String, val loss: TypeLoss? = null)

/** `"bigint"` in a configuration is short for `{"type": "bigint"}`. */
internal object PortableTargetSerializer : JsonTransformingSerializer<DialectConfig.PortableTarget>(DialectConfig.PortableTarget.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonPrimitive) JsonObject(mapOf("type" to element)) else element
}

/** `"time"` in a configuration is short for `{"kind": "time"}`. */
internal object PortableSourceSerializer : JsonTransformingSerializer<DialectConfig.PortableSource>(DialectConfig.PortableSource.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonPrimitive) JsonObject(mapOf("kind" to element)) else element
}

internal typealias PortableTargets = Map<PortableKind, @Serializable(PortableTargetSerializer::class) DialectConfig.PortableTarget>
internal typealias PortableSources = Map<String, @Serializable(PortableSourceSerializer::class) DialectConfig.PortableSource>
