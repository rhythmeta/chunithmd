package org.rhythmeta.chunithmd.wahlap

import org.rhythmeta.chunithmd.BuildConfig

internal object NetLinks {
    const val WECHAT = "com.tencent.mm"
    const val HOST = "chuni.thmd"
    const val ENTRY = "http://$HOST/"
    const val RETURN_URI = BuildConfig.NET_RETURN_SCHEME + "://import/net"
}
