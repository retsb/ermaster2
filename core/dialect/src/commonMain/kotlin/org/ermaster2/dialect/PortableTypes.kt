package org.ermaster2.dialect

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import org.ermaster2.model.Txt

/**
 * Neutral kinds of column types, through which a model is saved for another database: each configuration maps its
 * types to a kind ([DialectConfig.PortableRules.from]) and every kind back to a type of its own ([DialectConfig.PortableRules.to]).
 */
@Serializable
enum class PortableKind(val id: String) {
    @SerialName("int16")
    INT16("int16"),

    @SerialName("int32")
    INT32("int32"),

    @SerialName("int64")
    INT64("int64"),

    @SerialName("decimal")
    DECIMAL("decimal"),

    @SerialName("float32")
    FLOAT32("float32"),

    @SerialName("float64")
    FLOAT64("float64"),

    @SerialName("boolean")
    BOOLEAN("boolean"),

    @SerialName("char")
    CHAR("char"),

    @SerialName("varchar")
    VARCHAR("varchar"),

    @SerialName("text")
    TEXT("text"),

    @SerialName("binary")
    BINARY("binary"),

    @SerialName("varbinary")
    VARBINARY("varbinary"),

    @SerialName("blob")
    BLOB("blob"),

    @SerialName("date")
    DATE("date"),

    @SerialName("time")
    TIME("time"),

    @SerialName("timestamp")
    TIMESTAMP("timestamp"),

    @SerialName("timestamptz")
    TIMESTAMPTZ("timestamptz"),

    @SerialName("interval")
    INTERVAL("interval"),

    @SerialName("uuid")
    UUID("uuid"),

    @SerialName("json")
    JSON("json"),

    @SerialName("xml")
    XML("xml"),

    /** An IP address, IPv4 or IPv6 (PostgreSQL `inet`, MariaDB `inet6`). */
    @SerialName("inet")
    INET("inet"),

    /** A geometry of the OGC model (MySQL `geometry`, `point` …, H2 and SQL Server `geometry`); subtype and SRID are not kept. */
    @SerialName("geometry")
    GEOMETRY("geometry"),

    /** A vector of numbers with its dimensions (pgvector, Oracle, MariaDB, SQL Server `vector(3)`); the element format is not kept. */
    @SerialName("vector")
    VECTOR("vector"),

    /** Only as a target: an array type, for databases without arrays. */
    @SerialName("array")
    ARRAY("array"),
}

/** What a translation of a type loses. */
@Serializable
enum class TypeLoss {
    @SerialName("timeZone")
    TIME_ZONE,

    @SerialName("text")
    TEXT,

    @SerialName("jsonValidation")
    JSON_VALIDATION,

    @SerialName("arrayAsJson")
    ARRAY_AS_JSON,

    @SerialName("arrayAsText")
    ARRAY_AS_TEXT,

    @SerialName("utcUntil2038")
    UTC_UNTIL_2038,

    @SerialName("binaryUuid")
    BINARY_UUID,

    @SerialName("length")
    LENGTH,

    /** An interval of days to seconds: no months or years (H2). */
    @SerialName("intervalDayToSecond")
    INTERVAL_DAY_TO_SECOND,

    /** An interval of years and months: no days or times (H2). */
    @SerialName("intervalYearToMonth")
    INTERVAL_YEAR_TO_MONTH,

    /** A time of day stored as a time span since midnight (Oracle has no time type). */
    @SerialName("timeAsInterval")
    TIME_AS_INTERVAL,

    /** Text of a code page instead of Unicode (SQL Server `varchar` under a collation that is not UTF-8). */
    @SerialName("codePage")
    CODE_PAGE,

    /** Bits stored as a number (MySQL `bit(n)`). */
    @SerialName("bitsAsNumber")
    BITS_AS_NUMBER,

    /** Only the listed values were allowed: a check constraint takes that over (`enum`). */
    @SerialName("values")
    VALUES,

    /** An integer without its wider kind: large values no longer fit (`int unsigned` → `integer`). */
    RANGE;

    /** Short explanation for the report. */
    val message: String
        get() = when (this) {
            TIME_ZONE -> Txt.portableTypes.timeZoneNotStored
            TEXT -> Txt.portableTypes.storedTextFormatNotChecked
            JSON_VALIDATION -> Txt.portableTypes.storedTextValidJsonNot
            ARRAY_AS_JSON -> Txt.portableTypes.arrayStoredJson
            ARRAY_AS_TEXT -> Txt.portableTypes.arrayStoredText
            UTC_UNTIL_2038 -> Txt.portableTypes.convertedUtcOnlyPointsTime
            BINARY_UUID -> Txt.portableTypes.n16BytesNotReadableSql
            LENGTH -> Txt.portableTypes.lengthLimitedLongerValuesDo
            INTERVAL_DAY_TO_SECOND -> Txt.portableTypes.daysSecondsOnlyNoMonths
            INTERVAL_YEAR_TO_MONTH -> Txt.portableTypes.yearsMonthsOnlyNoDays
            TIME_AS_INTERVAL -> Txt.portableTypes.storedTimeSpanSinceMidnight
            CODE_PAGE -> Txt.portableTypes.onlyCodePageCharacters
            BITS_AS_NUMBER -> Txt.portableTypes.bitsStoredAsNumber
            VALUES -> Txt.portableTypes.valuesBecomeCheck
            RANGE -> Txt.portableTypes.largeValuesNoLongerFit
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

internal typealias PortableTargets = Map<
    PortableKind,
    @Serializable(PortableTargetSerializer::class)
    DialectConfig.PortableTarget
    >
internal typealias PortableSources = Map<
    String,
    @Serializable(PortableSourceSerializer::class)
    DialectConfig.PortableSource
    >
