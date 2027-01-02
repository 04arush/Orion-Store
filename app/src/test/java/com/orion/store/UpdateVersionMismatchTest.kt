package com.orion.store

import com.orion.store.data.AppItem
import com.orion.store.data.AppVariant
import com.orion.store.data.CatalogProcessor
import com.orion.store.data.InstalledBuild
import com.orion.store.data.Orbit
import com.orion.store.data.OrbitApp
import com.orion.store.platform.PkgInfo
import com.orion.store.data.Settings
import com.orion.store.data.VersionOption
import com.orion.store.data.availableUpdates
import com.orion.store.data.hasAvailableUpdate
import com.orion.store.data.toItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Releases whose name or files do not line up with the version the phone reports. Names and numbers are the real ones. */
class UpdateVersionMismatchTest {
    private fun release(v: String, date: String, tag: String = "", type: String = "Stable") =
        VersionOption(type, v, date, listOf(AppVariant("arm64-v8a", "https://example.com/$v.apk", name = "app-$v-arm64-v8a.apk")), tag)
    private fun app(vararg v: VersionOption) = AppItem(id = "nagram", name = "Nagram", packageName = "xyz.nextalone.nagram", latestVersion = v.first().version, availableVersions = v.toList())

    private val v1261 = release("13.2.2.1261", "2026-11-30T08:48:53Z", "1261")
    private val v1268 = release("13.4.6.1268", "2026-12-30T14:50:56Z", "1268")
    private val nagram = app(v1268, v1261)

    // region #435: Nagram's release is 13.4.6.1268, its APK says versionName 13.4.6 and versionCode 1268
    @Test fun aReleaseNamedWithItsVersionCodeIsNotOfferedAgainOnceInstalled() {
        assertFalse(hasAvailableUpdate(nagram, "13.4.6", installedVersionCode = 1268))
        // Also with the record an install leaves behind
        assertFalse(hasAvailableUpdate(nagram, "13.4.6", build = InstalledBuild("13.4.6", offered = "13.4.6.1268"), installedVersionCode = 1268))
    }

    @Test fun theUpdatesListDropsItToo() {
        val s = Settings(installedVersions = mapOf("nagram" to "13.4.6"))
        val now = java.time.Instant.parse("2026-12-31T12:00:00Z").toEpochMilli()
        fun offered(code: Long, name: String) = availableUpdates(listOf(nagram), s.copy(installedVersions = mapOf("nagram" to name)), now,
            mapOf("xyz.nextalone.nagram" to PkgInfo(true, name, versionCode = code))).map { it.id }
        assertEquals(emptyList<String>(), offered(1268, "13.4.6"))
        assertEquals(listOf("nagram"), offered(1261, "13.2.2"))
    }

    @Test fun aNewerBuildOfTheSameVersionIsStillOffered() {
        val rebuilt = app(release("13.4.6.1270", "2027-01-02T00:00:00Z", "1270"), v1268, v1261)
        assertTrue(hasAvailableUpdate(rebuilt, "13.4.6", installedVersionCode = 1268))
        assertFalse(hasAvailableUpdate(rebuilt, "13.4.6", installedVersionCode = 1270))
        assertTrue(hasAvailableUpdate(nagram, "13.2.2", installedVersionCode = 1261))
        // The installed build left the list: nothing proves it is the same one
        assertTrue(hasAvailableUpdate(app(v1268), "13.4.6", installedVersionCode = 1267))
    }

    @Test fun aVersionEndingInZeroMatchesAsWell() {
        assertFalse(hasAvailableUpdate(app(release("13.0.0.1255", "2026-10-25", "1255")), "13.0.0", installedVersionCode = 1255))
    }

    @Test fun aReleaseNamedOnlyByItsVersionCodeMatchesAsWell() {
        // Orbit reads the version from the tag, which is just "1268"
        val orbit = app(release("1268", "2026-12-30", "1268"), release("1261", "2026-11-30", "1261"))
        assertFalse(hasAvailableUpdate(orbit, "13.4.6", installedVersionCode = 1268))
        assertTrue(hasAvailableUpdate(orbit, "13.2.2", installedVersionCode = 1261))
    }

    @Test fun aSmallPatchNumberIsNeverTakenForAVersionCode() {
        assertTrue(hasAvailableUpdate(app(release("1.2.1", "2026-12-30")), "1.2", installedVersionCode = 1))
        assertTrue(hasAvailableUpdate(app(release("1.2.7", "2026-12-30")), "1.2", installedVersionCode = 7))
    }
    // endregion

    // region #403: from 7.0.1 on every Helper for Morphe release also has a debug APK, and GitHub lists that one first
    private fun helper(v: String, date: String, debug: Boolean = true) = CatalogProcessor.Release("v$v", "Release v$v", false, date,
        listOfNotNull("apk-download-helper-v$v-debug.apk".takeIf { debug }, "apk-download-helper-v$v.apk").map { Triple(it, "https://example.com/$it", 1L) })
    private val helperReleases = listOf(helper("7.5.0", "2026-12-22"), helper("7.3.1", "2026-12-14"), helper("7.0.1", "2026-11-25"), helper("7.0.0", "2026-11-25", debug = false))
    private fun entry(latest: Boolean) = OrbitApp("orbit:helper", "https://github.com/rushiranpise/helper-for-morphe", verifyLatestTag = latest)

    @Test fun aDebugApkBesideTheReleaseDoesNotHideTheRelease() {
        for (latest in listOf(false, true)) {
            val versions = Orbit.versionsOf(entry(latest), helperReleases)
            assertEquals("verifyLatestTag=$latest", listOf("7.5.0", "7.3.1", "7.0.1", "7.0.0"), versions.map { it.version })
            assertEquals("7.5.0", entry(latest).copy(versions = versions).toItem().latestVersion)
        }
    }

    @Test fun aReleaseWithOnlyADebugApkStaysHidden() {
        val only = CatalogProcessor.Release("v8.0.0", "Release v8.0.0", false, "2026-12-30", listOf(Triple("helper-v8.0.0-debug.apk", "https://example.com/d.apk", 1L)))
        assertEquals("7.5.0", Orbit.versionsOf(entry(true), listOf(only) + helperReleases).first().version)
    }
    // endregion

    // region #403 follow-up: Keyguard tags its releases by date (r20261231), while the app reports 4.1.0
    private fun dated(tag: String, title: String, date: String, vararg files: String) =
        CatalogProcessor.Release(tag, title, false, date, files.map { Triple(it, "https://example.com/$tag/$it", 1L) })
    private fun keyguardRelease(v: String, day: String, date: String) =
        dated("r$day", "Release v$v-$day", date, "androidApp-none-release.apk", "Keyguard-Mobile-$v.apk", "Keyguard-Watch-$v.apk")
    private val keyguardReleases = listOf(keyguardRelease("4.1.0", "20261231", "2026-12-31"), keyguardRelease("4.0.0", "20261228", "2026-12-28"), keyguardRelease("3.9.0", "20261123.1", "2026-11-23"))
    private val keyguard = OrbitApp("orbit:keyguard", "https://github.com/AChep/keyguard-app", packageName = "com.artemchep.keyguard")
    private fun item(o: OrbitApp, rel: List<CatalogProcessor.Release>) = o.copy(versions = Orbit.versionsOf(o, rel)).toItem()

    @Test fun aReleaseTaggedByDateTakesItsVersionFromTheFile() {
        val app = item(keyguard, keyguardReleases)
        assertEquals(listOf("4.1.0", "4.0.0", "3.9.0"), app.availableVersions.map { it.version })
        assertFalse(hasAvailableUpdate(app, "4.1.0", installedVersionCode = 130240244))
        assertTrue(hasAvailableUpdate(app, "4.0.0", installedVersionCode = 130240000))
    }

    @Test fun withoutAVersionInTheFileTheTitleIsUsedWhenItRepeatsTheTag() {
        val app = item(keyguard.copy(apkFilter = "androidApp-none"), keyguardReleases)
        assertFalse(hasAvailableUpdate(app, "4.1.0", installedVersionCode = 130240244))
        assertTrue(hasAvailableUpdate(app, "4.0.0", installedVersionCode = 130240000))
        // A number that only happens to be in the title is not the version
        val loose = listOf(dated("r20261231", "Fixes for Android 16.0", "2026-12-31", "app.apk"))
        assertEquals("r20261231", item(keyguard, loose).latestVersion)
    }

    @Test fun aDateBehindAVersionEndingInZeroIsTheSameBuild() {
        // The catalog reads Keyguard's version from the title "Release v4.1.0-20261231"
        val catalog = app(release("4.1.0.20261231", "2026-12-31"), release("4.0.0.20261228", "2026-12-28"))
        assertFalse(hasAvailableUpdate(catalog, "4.1.0"))
        assertTrue(hasAvailableUpdate(catalog, "4.0.0"))
        assertTrue(hasAvailableUpdate(app(release("4.1.0.5", "2026-12-31")), "4.1.0"))
    }

    @Test fun tagsStayWhenOnlySomeReleasesNameAVersion() {
        // r20261228 would otherwise rank above 4.1.0 and be offered as the newest
        val mixed = listOf(keyguardReleases[0], dated("r20261228", "Hotfix", "2026-12-28", "app.apk"))
        assertEquals(listOf("r20261231", "r20261228"), Orbit.versionsOf(keyguard, mixed).map { it.version })
    }

    @Test fun nagramInOrbitReadsItsFullVersionToo() {
        val rel = listOf(dated("1268", "13.4.6.1268", "2026-12-30", "Nagram-v13.4.6.1268-arm64-v8a.apk"), dated("1261", "13.2.2.1261", "2026-11-30", "Nagram-v13.2.2.1261-arm64-v8a.apk"))
        val app = item(OrbitApp("orbit:nagram", "https://github.com/NextAlone/Nagram"), rel)
        assertEquals("13.4.6.1268", app.latestVersion)
        assertFalse(hasAvailableUpdate(app, "13.4.6", installedVersionCode = 1268))
        assertTrue(hasAvailableUpdate(app, "13.2.2", installedVersionCode = 1261))
    }
    // endregion
}
