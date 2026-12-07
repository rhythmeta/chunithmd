package org.rhythmeta.chunithmd.collection

import org.rhythmeta.chunithmd.shared.localization.tr

object SongCollectionCodec {
    fun encode(collection: SongCollection): String =
        PortableCollectionCodec.encodeCode(CollectionExport(collection.name, collection.entries)) {
            tr("收藏夹过大，无法生成分享码")
        }

    fun webUrl(collection: SongCollection): String = SongCollectionLinks.webUrl(encode(collection))

    fun decode(text: String): CollectionExport = PortableCollectionCodec.decode(text) { error ->
        IllegalArgumentException(tr("分享码不完整或已损坏"), error)
    }
}
