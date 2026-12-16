package dev.omalauncher.linux

import dev.omalauncher.net.openHttp
import java.io.File
import java.io.RandomAccessFile

private const val DEBUP_VERSION = "5.0.0"
private const val DEBUP_URL = "https://github.com/Ruraam/debup/releases/download/v$DEBUP_VERSION/debup_${DEBUP_VERSION}_all.deb"
private const val DEBUP_BYTES = 75936L
private const val DEBUP_SHA = "52c1701d4e24c55610ec58d92115049e84d90de1c2753816cd12388d5abc0c14"

internal fun probeDebupDisk(dir: File): File {
    val part = File(dir, "debup-$DEBUP_VERSION.part")
    if (part.length() > DEBUP_BYTES) check(part.delete())
    if (part.length() < DEBUP_BYTES) {
        val conn = openHttp(DEBUP_URL, readTimeout = 20000)
        try {
            receiveRootfs(conn, part, signedSize = DEBUP_BYTES) { _, _ -> }
        } finally {
            conn.disconnect()
        }
    }
    if (rootfsSha256(part) != DEBUP_SHA) {
        part.delete()
        error("Debup SHA-256 mismatch")
    }
    val block = File(dir, "debup-$DEBUP_VERSION.ubd")
    RandomAccessFile(block, "rw").use { output ->
        output.setLength(0)
        output.write(part.readBytes())
        output.setLength((DEBUP_BYTES + 511) / 512 * 512)
        output.fd.sync()
    }
    return block
}

internal fun umlDiagnostics(hasPackage: Boolean): String {
    val checks = """
        echo UML_DIAGNOSTICS_BEGIN
        cat /proc/net/dev
        cat /proc/net/route
        cat /proc/meminfo | head -3
        getconf _NPROCESSORS_ONLN
        mkdir -p /dev/pts
        mount -t devpts devpts /dev/pts
        timeout 8 script -qec 'test -t 0 && stty rows 31 cols 91 && stty size | grep -qx "31 91"' /dev/null </dev/null && echo UML_PTY_RESIZE_OK || echo UML_PTY_RESIZE_FAILED
        timeout 6 perl -MIO::Socket::INET -e '
            socket(my ${'$'}sock,AF_INET,SOCK_DGRAM,0) or die "socket";
            my ${'$'}req=pack("a16s x22","lo",0);
            ioctl(${'$'}sock,0x8913,${'$'}req) or die "lo flags";
            my ${'$'}flags=unpack("x16s",${'$'}req);
            if (!(${'$'}flags & 1)) {
                ${'$'}req=pack("a16s x22","lo",${'$'}flags|1);
                ioctl(${'$'}sock,0x8914,${'$'}req) or die "lo up";
            }
            my ${'$'}server=IO::Socket::INET->new(LocalAddr=>"127.0.0.1",LocalPort=>0,Listen=>1,Proto=>"tcp") or die "listen";
            my ${'$'}client=IO::Socket::INET->new(PeerAddr=>"127.0.0.1",PeerPort=>${'$'}server->sockport,Proto=>"tcp") or die "connect";
            my ${'$'}peer=${'$'}server->accept or die "accept";
            syswrite(${'$'}client,"probe")==5 or die "send";
            my ${'$'}data="";
            while (length(${'$'}data)<5) {sysread(${'$'}peer,${'$'}data,5-length(${'$'}data),length(${'$'}data)) or die "recv"}
            die "mismatch" unless ${'$'}data eq "probe";
        ' && echo UML_TCP_LOOPBACK_OK || echo UML_TCP_LOOPBACK_FAILED
        if grep -q '^[^[:space:]]*[[:space:]]00000000[[:space:]]' /proc/net/route; then
            timeout 6 getent ahostsv4 deb.debian.org >/dev/null && echo UML_DNS_OK || echo UML_DNS_FAILED
            curl -q -4fsS --max-time 10 -o /dev/null https://deb.debian.org/debian/dists/trixie/InRelease && echo UML_HTTPS_OK || echo UML_HTTPS_FAILED
        else
            echo UML_NO_IPV4_DEFAULT_ROUTE
        fi
        dpkg --print-architecture
        dpkg-query -W bash curl jq libc6 apt dpkg
        (audit=$(dpkg --audit) && test -z "${'$'}audit") && echo UML_DPKG_AUDIT_OK || echo UML_DPKG_AUDIT_FAILED
        timeout 10 apt-get -s check && echo UML_APT_CHECK_OK || echo UML_APT_CHECK_FAILED
    """.trimIndent()
    val debup = if (hasPackage) {
        """
        (
          set -e
          work=$(mktemp -d /tmp/uml-debup.XXXXXXXX)
          trap 'rm -rf -- "${'$'}work"' EXIT
          cd "${'$'}work"
          head -c $DEBUP_BYTES /dev/ubdb > debup.deb
          echo "$DEBUP_SHA  debup.deb" | sha256sum -c -
          test "$(dpkg-deb -f debup.deb Version)" = "$DEBUP_VERSION"
          dpkg-deb -x debup.deb unpacked
          HOME="${'$'}work" timeout 10 ./unpacked/usr/local/bin/dbp help >/dev/null
          echo UML_DEBUP_5_HELP_OK
          timeout 10 apt-get -s --no-download install ./debup.deb
          echo UML_DEBUP_APT_SIMULATION_OK
        )
        test "$?" -eq 0 || echo UML_DEBUP_FAILED
        """.trimIndent()
    } else {
        "echo UML_DEBUP_NO_MEDIA"
    }
    return "(\n$checks\n$debup\necho UML_DIAGNOSTICS_END\n) </dev/null\n"
}
