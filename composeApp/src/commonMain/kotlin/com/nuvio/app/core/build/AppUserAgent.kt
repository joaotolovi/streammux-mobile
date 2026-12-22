package com.nuvio.app.core.build

internal val appUserAgent: String
    get() = stream.streammux.app.StreamMux.appAgent ?: "NuvioMobile/${AppVersionConfig.VERSION_NAME.ifBlank { "dev" }}"
