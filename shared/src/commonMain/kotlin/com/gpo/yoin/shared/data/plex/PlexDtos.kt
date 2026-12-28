package com.gpo.yoin.shared.data.plex

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.listSerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * Wire models. Everything is optional: Plex leaves out what it doesn't know. Its JSON comes from its XML, so the same
 * number arrives as 12 or "12" and the same flag as true, 1 or "1" (the documentation's own examples have both).
 */

internal val PlexJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

/** A value that can't be read is null, so one odd field never costs a whole page. */
@OptIn(ExperimentalSerializationApi::class)
internal abstract class FlexSerializer<T : Any>(
    name: String,
    private val read: (String) -> T?,
) : KSerializer<T?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(name, PrimitiveKind.STRING).nullable

    override fun deserialize(decoder: Decoder): T? =
        ((decoder as JsonDecoder).decodeJsonElement() as? JsonPrimitive)?.contentOrNull?.let(read)

    override fun serialize(encoder: Encoder, value: T?) = throw UnsupportedOperationException("Read only")
}

internal object FlexLong : FlexSerializer<Long>("PlexLong", { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() })
internal object FlexInt : FlexSerializer<Int>("PlexInt", { it.toIntOrNull() ?: it.toDoubleOrNull()?.toInt() })
internal object FlexDouble : FlexSerializer<Double>("PlexDouble", { it.toDoubleOrNull() })
internal object FlexBoolean : FlexSerializer<Boolean>("PlexBoolean", { it == "1" || it.equals("true", ignoreCase = true) })

/** A list without the items that can't be read, so one odd item never costs a whole page. A lone item is a list of one. */
@OptIn(ExperimentalSerializationApi::class)
internal class LenientList<T : Any>(private val item: KSerializer<T>) : KSerializer<List<T>> {
    override val descriptor: SerialDescriptor = listSerialDescriptor(item.descriptor)

    override fun deserialize(decoder: Decoder): List<T> {
        val json = decoder as JsonDecoder
        val items = when (val element = json.decodeJsonElement()) {
            is JsonArray -> element
            is JsonObject -> listOf(element)
            else -> emptyList()
        }
        return items.mapNotNull {
            try {
                json.json.decodeFromJsonElement(item, it)
            } catch (e: IllegalArgumentException) {
                // SerializationException is one too.
                null
            }
        }
    }

    override fun serialize(encoder: Encoder, value: List<T>) = throw UnsupportedOperationException("Read only")
}

// ------------------------------------------------------------------- plex.tv

@Serializable
internal class PinDto(
    @Serializable(FlexLong::class) val id: Long? = null,
    val code: String? = null,
    @Serializable(FlexInt::class) val expiresIn: Int? = null,
    val authToken: String? = null,
)

@Serializable
internal class UserDto(
    val uuid: String? = null,
    val username: String? = null,
    val title: String? = null,
    val thumb: String? = null,
    val subscription: SubscriptionDto? = null,
)

@Serializable
internal class SubscriptionDto(@Serializable(FlexBoolean::class) val active: Boolean? = null)

@Serializable
internal class ResourceDto(
    val name: String? = null,
    val clientIdentifier: String? = null,
    val provides: String? = null,
    val productVersion: String? = null,
    val accessToken: String? = null,
    @Serializable(FlexBoolean::class) val owned: Boolean? = null,
    @Serializable(LenientList::class) val connections: List<ConnectionDto> = emptyList(),
)

@Serializable
internal class ConnectionDto(
    val uri: String? = null,
    @Serializable(FlexBoolean::class) val local: Boolean? = null,
    @Serializable(FlexBoolean::class) val relay: Boolean? = null,
)

// -------------------------------------------------------------------- server

@Serializable
internal class EnvelopeDto(@SerialName("MediaContainer") val container: ContainerDto? = null)

@Serializable
internal class ContainerDto(
    @Serializable(FlexInt::class) val offset: Int? = null,
    @Serializable(FlexInt::class) val totalSize: Int? = null,
    val machineIdentifier: String? = null,
    // What every item has in common is sent once, here ("hoisted").
    val librarySectionID: String? = null,
    val parentRatingKey: String? = null,
    val parentTitle: String? = null,
    val parentThumb: String? = null,
    @Serializable(FlexInt::class) val parentYear: Int? = null,
    val grandparentRatingKey: String? = null,
    val grandparentTitle: String? = null,
    val grandparentThumb: String? = null,
    @SerialName("Metadata") @Serializable(LenientList::class) val metadata: List<MetadataDto> = emptyList(),
    @SerialName("Directory") @Serializable(LenientList::class) val directory: List<MetadataDto> = emptyList(),
    @SerialName("Hub") @Serializable(LenientList::class) val hubs: List<HubDto> = emptyList(),
    @Serializable(FlexInt::class) val generalDecisionCode: Int? = null,
    val generalDecisionText: String? = null,
    @Serializable(FlexInt::class) val directPlayDecisionCode: Int? = null,
    @Serializable(FlexInt::class) val terminationCode: Int? = null,
    val terminationText: String? = null,
)

@Serializable
internal class HubDto(
    val type: String? = null,
    @Serializable(FlexBoolean::class) val more: Boolean? = null,
    @SerialName("Metadata") @Serializable(LenientList::class) val metadata: List<MetadataDto> = emptyList(),
    @SerialName("Directory") @Serializable(LenientList::class) val directory: List<MetadataDto> = emptyList(),
)

/** An artist, album, track, playlist or library. */
@Serializable
internal data class MetadataDto(
    val ratingKey: String? = null,
    val key: String? = null,
    val guid: String? = null,
    val type: String? = null,
    val title: String? = null,
    val titleSort: String? = null,
    val originalTitle: String? = null,
    val summary: String? = null,
    val studio: String? = null,
    val librarySectionID: String? = null,
    val parentRatingKey: String? = null,
    val parentTitle: String? = null,
    val parentThumb: String? = null,
    @Serializable(FlexInt::class) val parentIndex: Int? = null,
    @Serializable(FlexInt::class) val parentYear: Int? = null,
    val grandparentRatingKey: String? = null,
    val grandparentTitle: String? = null,
    val grandparentThumb: String? = null,
    @Serializable(FlexInt::class) val index: Int? = null,
    @Serializable(FlexInt::class) val absoluteIndex: Int? = null,
    @Serializable(FlexInt::class) val year: Int? = null,
    val originallyAvailableAt: String? = null,
    @Serializable(FlexLong::class) val duration: Long? = null,
    val thumb: String? = null,
    val composite: String? = null,
    @Serializable(FlexDouble::class) val userRating: Double? = null,
    @Serializable(FlexInt::class) val viewCount: Int? = null,
    @Serializable(FlexLong::class) val lastViewedAt: Long? = null,
    @Serializable(FlexLong::class) val addedAt: Long? = null,
    @Serializable(FlexLong::class) val updatedAt: Long? = null,
    @Serializable(FlexInt::class) val leafCount: Int? = null,
    @Serializable(FlexInt::class) val childCount: Int? = null,
    @Serializable(FlexBoolean::class) val smart: Boolean? = null,
    val playlistType: String? = null,
    @SerialName("Genre") @Serializable(LenientList::class) val genres: List<TagDto> = emptyList(),
    @SerialName("Format") @Serializable(LenientList::class) val formats: List<TagDto> = emptyList(),
    @SerialName("Subformat") @Serializable(LenientList::class) val subformats: List<TagDto> = emptyList(),
    @SerialName("Media") @Serializable(LenientList::class) val media: List<MediaDto> = emptyList(),
)

@Serializable
internal class TagDto(val tag: String? = null)

@Serializable
internal class MediaDto(
    @Serializable(FlexInt::class) val bitrate: Int? = null,
    @Serializable(FlexInt::class) val audioChannels: Int? = null,
    val container: String? = null,
    val audioCodec: String? = null,
    @SerialName("Part") @Serializable(LenientList::class) val parts: List<PartDto> = emptyList(),
)

@Serializable
internal class PartDto(
    val key: String? = null,
    val file: String? = null,
    val container: String? = null,
    val decision: String? = null,
    @Serializable(FlexLong::class) val size: Long? = null,
    @SerialName("Stream") @Serializable(LenientList::class) val streams: List<StreamDto> = emptyList(),
)

@Serializable
internal class StreamDto(
    @Serializable(FlexInt::class) val streamType: Int? = null,
    val key: String? = null,
    val codec: String? = null,
    val format: String? = null,
    /** Lyrics: the agent they came from. */
    val provider: String? = null,
    @Serializable(FlexBoolean::class) val timed: Boolean? = null,
    @Serializable(FlexInt::class) val samplingRate: Int? = null,
    @Serializable(FlexInt::class) val bitDepth: Int? = null,
    @Serializable(FlexInt::class) val channels: Int? = null,
) {
    companion object {
        const val AUDIO = 2
        const val LYRICS = 4
    }
}
