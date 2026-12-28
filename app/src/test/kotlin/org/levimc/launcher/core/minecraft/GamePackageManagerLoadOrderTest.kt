package org.levimc.launcher.core.minecraft

import org.junit.Assert.assertEquals
import org.junit.Test

class GamePackageManagerLoadOrderTest {

    @Test
    fun maesdkPrerequisitesLoadBeforeMaesdk() {
        val requiredLibs = listOf(
            "libc++_shared.so",
            "libfmod.so",
            "libMediaDecoders_Android.so",
            "libminecraftpe.so",
            "libpairipcore.so",
        )
        val patchInjectedLibs = listOf("libpairipcore.so")
        val needed = mapOf(
            "libminecraftpe.so" to listOf("libc++_shared.so", "libpairipcore.so"),
            "libmaesdk.so" to listOf("libpairipcore.so", "libc++_shared.so"),
            "libPlayFabMultiplayer.so" to listOf("libc++_shared.so"),
        )

        val ordered = GamePackageManager.orderSdkLibraries(requiredLibs, patchInjectedLibs) {
            needed[it].orEmpty()
        }

        assertEquals(
            listOf(
                "libc++_shared.so",
                "libfmod.so",
                "libMediaDecoders_Android.so",
                "libpairipcore.so",
                "libmaesdk.so",
                "libPlayFabMultiplayer.so",
                "libminecraftpe.so",
            ),
            ordered,
        )
    }

    @Test
    fun maesdkPreloadListPutsInjectedPrerequisitesFirst() {
        val patchInjectedLibs = listOf("libpairipcore.so")
        val needed = mapOf(
            "libmaesdk.so" to listOf("libc++_shared.so", "libpairipcore.so"),
            "libpairipcore.so" to listOf("libc++_shared.so"),
        )

        val ordered = GamePackageManager.orderSdkLibraries(listOf("libmaesdk.so"), patchInjectedLibs) {
            needed[it].orEmpty()
        }

        assertEquals(listOf("libpairipcore.so", "libmaesdk.so"), ordered)
    }
}
