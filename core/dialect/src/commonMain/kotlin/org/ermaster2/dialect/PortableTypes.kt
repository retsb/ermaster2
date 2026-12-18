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
enum class PortableKind {
    @SerialName("int16") INT16,
    @SerialName("int32") INT32,
    @SerialName("int64") INT64,
    @SerialName("decimal") DECIMAL,
    @SerialName("float32") FLOAT32,
    @SerialName("float64") FLOAT64,
    @SerialName("boolean") BOOLEAN,
    @SerialName("char") CHAR,
    @SerialName("varchar") VARCHAR,
    @SerialName("text") TEXT,
    @SerialName("binary") BINARY,
    @SerialName("varbinary") VARBINARY,
    @SerialName("blob") BLOB,
    @SerialName("date") DATE,
    @SerialName("time") TIME,
    @SerialName("timestamp") TIMESTAMP,
    @SerialName("timestamptz") TIMESTAMPTZ,
    @SerialName("interval") INTERVAL,
    @SerialName("uuid") UUID,
    @SerialName("json") JSON,
    @SerialName("xml") XML,

    /** Only as a target: an array type, for databases without arrays. */
    @SerialName("array") ARRAY,
}

/** What a translation through [DialectConfig.PortableRules.to] loses. */
@Serializable
enum class TypeLoss {
    @SerialName("timeZone") TIME_ZONE,
    @SerialName("text") TEXT,
    @SerialName("jsonValidation") JSON_VALIDATION,
    @SerialName("arrayAsJson") ARRAY_AS_JSON,
    @SerialName("arrayAsText") ARRAY_AS_TEXT;

    /** Short explanation for the report. */
    val message: String
        get() = when (this) {
            TIME_ZONE -> tr("die Zeitzone wird nicht gespeichert", "the time zone is not stored")
            TEXT -> tr("als Text gespeichert, ohne Prüfung des Formats", "stored as text, the format is not checked")
            JSON_VALIDATION -> tr("als Text gespeichert, gültiges JSON wird nicht geprüft", "stored as text, valid JSON is not checked")
            ARRAY_AS_JSON -> tr("das Array wird als JSON gespeichert", "the array is stored as JSON")
            ARRAY_AS_TEXT -> tr("das Array wird als Text gespeichert", "the array is stored as text")
        }
}

/** A column type in neutral terms: [kind], the modifier of the source type (e.g. `20` or `10, 2`) and whether it is an array. */
data class PortableType(val kind: PortableKind, val arguments: List<String>? = null, val array: Boolean = false)

/** A type of the target database for a [PortableType]; [loss] says what the translation loses, `null` = nothing. */
data class TargetType(val type: String, val loss: TypeLoss? = null)

/** `"bigint"` in a configuration is short for `{"type": "bigint"}`. */
internal object PortableTargetSerializer : JsonTransformingSerializer<DialectConfig.PortableTarget>(DialectConfig.PortableTarget.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonPrimitive) JsonObject(mapOf("type" to element)) else element
}

internal typealias PortableTargets = Map<PortableKind, @Serializable(PortableTargetSerializer::class) DialectConfig.PortableTarget>
