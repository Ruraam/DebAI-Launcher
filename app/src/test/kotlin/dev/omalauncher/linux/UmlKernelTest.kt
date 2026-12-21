package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class UmlKernelTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun onlyExplicitMediaAndEnvironmentReachTheKernel() {
        val dir = folder.newFolder("probe")
        val disk = folder.newFile("disk")
        val native = folder.newFolder("lib")
        val normal = umlKernelCommand(native, dir, disk)
        assertEquals(setOf("PATH", "TMPDIR", "HOME"), normal.environment().keys)
        assertTrue("hostfs=${dir.absolutePath}/hostfs" in normal.command())
        assertTrue("ubd0=${disk.absolutePath}" in normal.command())
        assertTrue("con0=fd:0,fd:1" in normal.command())
        assertTrue(normal.command().none { it.startsWith("ubd1") })
        val media = folder.newFile("package")
        assertEquals(normal.command() + "ubd1r=${media.absolutePath}", umlKernelCommand(native, dir, disk, media).command())
    }

    @Test
    fun memorySizeReachesTheKernelOnlyForOfferedSizes() {
        val dir = folder.newFolder("probe-mem")
        val disk = folder.newFile("disk-mem")
        val native = folder.newFolder("lib-mem")
        assertTrue("mem=256M" in umlKernelCommand(native, dir, disk).command())
        for (mib in UML_MEMORY_CHOICES) {
            assertTrue("mem=${mib}M" in umlKernelCommand(native, dir, disk, memoryMib = mib).command())
        }
        var rejected = false
        try {
            umlKernelCommand(native, dir, disk, memoryMib = 128)
        } catch (e: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun netCommandRunsTheKernelThroughUmnetWithExplicitDns() {
        val dir = folder.newFolder("probe-net")
        val disk = folder.newFile("disk-net")
        val native = folder.newFolder("lib-net")
        val normal = umlKernelCommand(native, dir, disk)
        val net = umlKernelCommand(native, dir, disk, net = UmlNetConfig("192.0.2.1", null))
        val command = net.command()
        assertEquals(File(native, "libumnet.so").absolutePath, command[0])
        assertTrue(command.contains("--passt"))
        assertEquals(File(native, "libumpasst.so").absolutePath, command[command.indexOf("--passt") + 1])
        assertEquals("192.0.2.1", command[command.indexOf("--dns") + 1])
        assertEquals("none", command[command.indexOf("--ipv6-dns") + 1])
        assertTrue(command.contains("fd00::2/64"))
        assertEquals(normal.command(), command.subList(command.indexOf("--") + 1, command.size))
        assertEquals(setOf("PATH", "TMPDIR", "HOME"), net.environment().keys)
    }

    @Test
    fun supervisorCommandUsesUmlrunWithSocketAndSecondMedia() {
        val dir = folder.newFolder("probe-sup")
        val disk = folder.newFile("disk-sup")
        val native = folder.newFolder("lib-sup")
        val media = folder.newFile("supervisor.deb")
        val sock = File(dir, "supervisor.sock")
        val command = umlKernelCommand(
            native, dir, disk,
            net = UmlNetConfig("192.0.2.1", null),
            supervisorMedia = media,
            supervisorSock = sock,
            initMedia = File(dir, "init.ubd"),
        ).command()
        assertEquals(File(native, "libumlrun.so").absolutePath, command[0])
        assertEquals(sock.absolutePath, command[command.indexOf("--supervisor-sock") + 1])
        assertTrue(command.contains("ubd3r=${dir.absolutePath}/init.ubd"))
        assertTrue(command.contains("ubd2r=${media.absolutePath}"))
        assertTrue(command.none { it == File(native, "libumnet.so").absolutePath })
    }

    @Test
    fun supervisorDeviceComesFromTheDiscoveryEchoOnly() {
        assertEquals("/dev/ttyS64", supervisorDeviceFrom(listOf("UML_SUPERVISOR_DEVICE=/dev/ttyS64")))
        assertEquals(null, supervisorDeviceFrom(listOf("UML_SUPERVISOR_DEVICE=")))
        assertEquals(
            null,
            supervisorDeviceFrom(listOf("echo UML_SUPERVISOR_DEVICE=\${dev:+/dev/\$dev}")),
        )
        assertEquals(
            "/dev/ttyS65",
            supervisorDeviceFrom(
                listOf(
                    "UML_SUPERVISOR_DEVICE=/dev/ttyS64",
                    "# UML_SUPERVISOR_DEVICE=/dev/ttyS65",
                ),
            ),
        )
    }

    @Test
    fun guestDnsRejectsAnythingThatIsNotAnIpAddress() {
        val config = selectGuestDns(listOf("1.2.3.4; rm -rf /", "2001:db8::1%wlan0", "10.0.0.1", "not-an-ip"))
        assertEquals("10.0.0.1", config.dns4)
        assertEquals("2001:db8::1", config.dns6)
        assertEquals("2001:db8::1", selectGuestDns(listOf("fe80::1%wlan0", "2001:db8::1")).dns6)
        assertEquals(UmlNetConfig(null, null), selectGuestDns(listOf("::bad zone", "999.1.1.1/24")))
    }

    @Test
    fun pssAndProcessLabelsReadProcText() {
        assertEquals(4242L, parsePssKb("RssFile: 1 kB\nPss:     4242 kB\n"))
        assertEquals(null, parsePssKb("Rss: 1 kB\n"))
        assertEquals(99L, parseKbField("VmRSS:\t 99 kB\n", "VmRSS:"))
        assertEquals("stub", umlProcessLabel("uml-userspace"))
        assertEquals("relay", umlProcessLabel("/data/app/lib/libumlrun.so --passt"))
        assertEquals("kernel", umlProcessLabel("/data/app/lib/libuml.so mem=256M"))
        assertEquals("umnet", umlProcessLabel("/data/app/lib/libumnet.so --passt /data/app/lib/libumpasst.so -- /data/app/lib/libuml.so"))
        assertEquals("passt", umlProcessLabel("/data/app/lib/libumpasst.so -f -F 3"))
        assertEquals("passt", umlProcessLabel("passt -f -F 3 -t none"))
        assertEquals("stub", umlProcessLabel("/data/app/lib/libumlstub.so stub"))
        assertEquals(null, umlProcessLabel("com.example.app"))
    }

    @Test
    fun refusesRedirectedOrPopulatedHostDirectory() {
        val native = folder.newFolder("lib")
        val disk = folder.newFile("disk")
        val dir = folder.newFolder("probe")
        val other = folder.newFolder("other")
        val path = dir.resolve("hostfs").toPath()
        Files.createSymbolicLink(path, other.toPath())
        assertTrue(runCatching { umlKernelCommand(native, dir, disk) }.isFailure)
        Files.delete(path)
        Files.createDirectory(path)
        Files.createFile(path.resolve("existing"))
        assertTrue(runCatching { umlKernelCommand(native, dir, disk) }.isFailure)
        assertTrue(Files.exists(path.resolve("existing")))
    }

    @Test
    fun cpusAndUserspaceModeReachTheKernelExplicitly() {
        val dir = folder.newFolder("probe-cpu")
        val disk = folder.newFile("disk-cpu")
        val native = folder.newFolder("lib-cpu")
        val single = umlKernelCommand(native, dir, disk).command()
        assertTrue(single.none { it.startsWith("ncpus=") })
        assertTrue(single.none { it.startsWith("seccomp=") })
        val four = umlKernelCommand(native, dir, disk, cpus = 4, seccomp = true).command()
        assertTrue("ncpus=4" in four)
        assertTrue("seccomp=on" in four)
        assertTrue("ncpus=2" in umlKernelCommand(native, dir, disk, cpus = 2, seccomp = true).command())
        var rejected = false
        try {
            umlKernelCommand(native, dir, disk, cpus = 3)
        } catch (e: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }
}
