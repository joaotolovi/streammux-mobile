package com.nuvio.app.features.updater

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.AppVersionConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import stream.streammux.app.StreamMux
import stream.streammux.app.StreamMuxConfig

/** The updater reads the answer of streammux.stream/updates (the portal's lib/app-files.ts). */
class UpdatesFromOurSiteTest {
    @Before
    fun onlyInOurEdition() = assumeTrue(StreamMuxConfig.ENABLED)

    @Test
    fun aNewerVersionOfOursIsOffered() {
        assertTrue(AppFeaturePolicy.inAppUpdaterEnabled && AppUpdaterPlatform.isSupported)
        assertTrue(Regex("https://streammux\\.stream/updates/[a-z]+/repos/streammux/phone/").matches(assertNotNull(StreamMux.updates)))
        val answer = """{"tag_name":"9.9.9","name":"StreamMux 9.9.9","body":"Novidades","draft":false,"prerelease":false,"html_url":null,
            "assets":[{"name":"StreamMux-9.9.9.apk","browser_download_url":"https://streammux.stream/download/StreamMux-9.9.9.apk",
            "size":42,"content_type":"application/vnd.android.package-archive"}]}"""
        val update = assertNotNull(AppUpdaterRepository.selectUpdate(answer, UpdateChannel.STABLE, listOf("arm64-v8a")))
        assertEquals("https://streammux.stream/download/StreamMux-9.9.9.apk", update.assetUrl)
        assertTrue(VersionUtils.isRemoteNewer(update.tag, AppVersionConfig.VERSION_NAME))
        assertFalse(VersionUtils.isRemoteNewer(AppVersionConfig.VERSION_NAME, AppVersionConfig.VERSION_NAME))
        assertEquals(UpdateChannel.STABLE, UpdateChannel.defaultForVersion(AppVersionConfig.VERSION_NAME))
    }
}
