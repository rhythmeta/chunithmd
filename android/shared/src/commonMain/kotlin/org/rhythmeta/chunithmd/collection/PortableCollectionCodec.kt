@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
package org.rhythmeta.chunithmd.collection

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.io.encoding.Base64

internal const val CollectionMaxRawSize = 1_000_000

@Serializable private data class SharedCollectionMessage(
    @ProtoNumber(1) val name: String = "",
    @ProtoNumber(2) val entries: List<SharedCollectionEntry> = emptyList(),
)
@Serializable private data class SharedCollectionEntry(
    @ProtoNumber(1) val songId: String = "",
    @ProtoNumber(2) val chartType: String = "",
    @ProtoNumber(3) val difficulty: String = "",
)

/** Protobuf and raw DEFLATE wire format shared by the clients and the dashboard. */
object PortableCollectionCodec {
    @Throws(Exception::class)
    fun encode(collection: CollectionExport): String =
        SongCollectionLinks.webUrl(encodeCode(collection) { "收藏夹过大" })

    internal fun encodeCode(collection: CollectionExport, sizeError: () -> String): String {
        val value = collection.validated()
        val message = SharedCollectionMessage(
            value.name,
            value.entries.map { SharedCollectionEntry(it.songId, it.chartType, it.difficulty) },
        )
        val bytes = ProtoBuf.encodeToByteArray(SharedCollectionMessage.serializer(), message)
        require(bytes.size <= CollectionMaxRawSize, sizeError)
        val compressed = deflateCollection(bytes, compress = true)
        val code = SongCollectionLinks.Prefix + Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(compressed)
        require(code.length <= SongCollectionLinks.MaxCodeSize, sizeError)
        return code
    }

    @Throws(Exception::class)
    fun decode(text: String): CollectionExport = decode(text) { it }

    internal fun decode(text: String, mapPayloadError: (Exception) -> Exception): CollectionExport {
        val code = SongCollectionLinks.extractCode(text).removePrefix(SongCollectionLinks.Prefix)
        val value = try {
            val bytes = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(code)
            ProtoBuf.decodeFromByteArray(
                SharedCollectionMessage.serializer(),
                deflateCollection(bytes, compress = false),
            )
        } catch (error: Exception) {
            throw mapPayloadError(error)
        }
        return CollectionExport(value.name, value.entries.map { CollectionEntry(it.songId, it.chartType, it.difficulty) }).validated()
    }
}

internal expect fun deflateCollection(bytes: ByteArray, compress: Boolean): ByteArray
