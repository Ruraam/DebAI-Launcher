package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Test

class CompatibilityTest {
    @Test fun normalizesAndroidAbiGuestAndDebianArchNames() {
        assertEquals("arm64", normalizeArchitecture("arm64-v8a"))
        assertEquals("arm64", normalizeArchitecture("aarch64"))
        assertEquals("arm64", normalizeArchitecture("arm64"))
        assertEquals("arm64", normalizeArchitecture(" ARM64 "))
        assertEquals("amd64", normalizeArchitecture("x86_64"))
        assertEquals("amd64", normalizeArchitecture("amd64"))
        assertEquals("armhf", normalizeArchitecture("armeabi-v7a"))
        assertEquals("armhf", normalizeArchitecture("armhf"))
        assertEquals("i386", normalizeArchitecture("x86"))
        assertEquals("i386", normalizeArchitecture("i386"))
        assertEquals("all", normalizeArchitecture("all"))
    }

    @Test fun classifiesDeclaredVerifiedUnknownAndIncompatible() {
        assertEquals(
            CompatState.DeclaredCompatible,
            compatStateOf(listOf("amd64", "arm64", "armhf", "i386"), "arm64", null),
        )
        assertEquals(
            CompatState.DeclaredCompatible,
            compatStateOf(listOf("all"), "arm64", null),
        )
        assertEquals(
            CompatState.DeclaredCompatible,
            compatStateOf(listOf("arm64"), "aarch64", null),
        )
        assertEquals(
            CompatState.DeclaredCompatible,
            compatStateOf(listOf("arm64"), "arm64-v8a", null),
        )
        assertEquals(CompatState.Unknown, compatStateOf(emptyList(), "arm64", null))
        assertEquals(
            CompatState.DeclaredIncompatible,
            compatStateOf(listOf("amd64", "i386"), "arm64", null),
        )
        assertEquals(
            CompatState.VerifiedCompatible,
            compatStateOf(emptyList(), "arm64", "aarch64"),
        )
        assertEquals(
            CompatState.VerifiedCompatible,
            compatStateOf(listOf("amd64"), "arm64", "arm64"),
        )
        assertEquals(
            CompatState.DeclaredIncompatible,
            compatStateOf(listOf("arm64"), "arm64", "amd64"),
        )
    }

    @Test fun unknownArchitecturesAreNotIncompatible() {
        val pkg =
            Package(
                name = "mystery",
                version = "",
                description = "",
                repo = "owner/mystery",
                installed = false,
                debupRepo = "owner/mystery",
            )
        assertEquals(CompatState.Unknown, pkg.compatState("arm64"))
        val multi = pkg.copy(architectures = listOf("amd64", "arm64"))
        assertEquals(CompatState.DeclaredCompatible, multi.compatState("arm64-v8a"))
    }
}
