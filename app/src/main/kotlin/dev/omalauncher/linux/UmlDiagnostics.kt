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

internal fun umlNetConfigScript(net: UmlNetConfig): String {
    val dns4 = net.dns4?.let { "printf '%s\\n' 'nameserver $it' > /etc/resolv.conf\n" } ?: ""
    val dns6 = net.dns6?.let { "printf '%s\\n' 'nameserver $it' >> /etc/resolv.conf\n" } ?: ""
    val dns6Check = if (net.dns6 != null) {
        """
        timeout 10 getent ahostsv6 deb.debian.org >/dev/null && echo UML_DNS6_OK || echo UML_DNS6_FAILED
        """.trimIndent()
    } else {
        "echo UML_DNS6_NO_SERVER"
    }
    return """
        echo UML_NET_BEGIN
        perl -e '
            use Socket;
            socket(my ${'$'}s, AF_INET, SOCK_DGRAM, 0) or die "socket ${'$'}!";
            sub addr_req { my (${'$'}name, ${'$'}packed) = @_; my ${'$'}r = "\0" x 32; substr(${'$'}r, 0, 16) = pack("a16", ${'$'}name); substr(${'$'}r, 16, 16) = ${'$'}packed; ${'$'}r }
            my ${'$'}get = ("\0" x 32); substr(${'$'}get, 0, 16) = pack("a16", "vec0");
            ioctl(${'$'}s, 0x8913, ${'$'}get) or die "flags ${'$'}!";
            my ${'$'}flags = unpack("v", substr(${'$'}get, 16, 2));
            my ${'$'}a = addr_req("vec0", sockaddr_in(0, inet_aton("10.0.2.15"))); ioctl(${'$'}s, 0x8916, ${'$'}a) or die "addr ${'$'}!";
            my ${'$'}m = addr_req("vec0", sockaddr_in(0, inet_aton("255.255.255.0"))); ioctl(${'$'}s, 0x891c, ${'$'}m) or die "mask ${'$'}!";
            my ${'$'}set = ("\0" x 32); substr(${'$'}set, 0, 16) = pack("a16", "vec0"); substr(${'$'}set, 16, 2) = pack("v", ${'$'}flags | 1);
            ioctl(${'$'}s, 0x8914, ${'$'}set) or die "up ${'$'}!";
            my ${'$'}route = "\0" x 144;
            substr(${'$'}route, 8, 16) = sockaddr_in(0, inet_aton("0.0.0.0"));
            substr(${'$'}route, 24, 16) = sockaddr_in(0, inet_aton("10.0.2.2"));
            substr(${'$'}route, 40, 16) = sockaddr_in(0, inet_aton("0.0.0.0"));
            substr(${'$'}route, 56, 2) = pack("v", 3);
            ioctl(${'$'}s, 0x890b, ${'$'}route) or die "route ${'$'}!";
        ' && echo UML_NET_V4_CONFIG_OK || echo UML_NET_V4_CONFIG_FAILED
        $dns4
        cat /proc/net/dev
        cat /proc/net/route
        perl -e '
            use Socket;
            socket(my ${'$'}s4, AF_INET, SOCK_DGRAM, 0) or die "socket4 ${'$'}!";
            my ${'$'}idxreq = ("\0" x 32); substr(${'$'}idxreq, 0, 16) = pack("a16", "vec0");
            ioctl(${'$'}s4, 0x8933, ${'$'}idxreq) or die "ifindex ${'$'}!";
            my ${'$'}idx = unpack("l", substr(${'$'}idxreq, 16, 4));
            my ${'$'}get = ("\0" x 32); substr(${'$'}get, 0, 16) = pack("a16", "vec0");
            ioctl(${'$'}s4, 0x8913, ${'$'}get) or die "flags ${'$'}!";
            my ${'$'}flags = unpack("v", substr(${'$'}get, 16, 2));
            my ${'$'}set = ("\0" x 32); substr(${'$'}set, 0, 16) = pack("a16", "vec0"); substr(${'$'}set, 16, 2) = pack("v", ${'$'}flags | 1);
            ioctl(${'$'}s4, 0x8914, ${'$'}set) or die "up ${'$'}!";
            socket(my ${'$'}s6, AF_INET6, SOCK_DGRAM, 0) or die "socket6 ${'$'}!";
            my ${'$'}r6 = ("\0" x 24);
            substr(${'$'}r6, 0, 16) = Socket::inet_pton(AF_INET6, "fd00::2");
            substr(${'$'}r6, 16, 4) = pack("I", 64);
            substr(${'$'}r6, 20, 4) = pack("l", ${'$'}idx);
            ioctl(${'$'}s6, 0x8916, ${'$'}r6) or die "addr6 ${'$'}!";
        ' && echo UML_IPV6_ADDR_OK || echo UML_IPV6_ADDR_FAILED
        $dns6
        for i in 1 2 3 4 5; do grep -q '^00000000000000000000000000000000 00' /proc/net/ipv6_route && break; sleep 1; done
        grep -q '^00000000000000000000000000000000 00' /proc/net/ipv6_route && echo UML_IPV6_ROUTE_OK || echo UML_IPV6_ROUTE_FAILED
        cat /proc/net/if_inet6
        $dns6Check
        timeout 15 curl -q -6fsS -o /dev/null https://deb.debian.org/debian/dists/trixie/InRelease && echo UML_HTTPS6_OK || echo UML_HTTPS6_FAILED
        echo UML_NET_END
    """.trimIndent() + "\n"
}

internal fun umlOnlineScript(hasPackage: Boolean): String {
    val debup = if (hasPackage) {
        """
        (
          set -e
          head -c $DEBUP_BYTES /dev/ubdb > /tmp/debup.deb
          echo "$DEBUP_SHA  /tmp/debup.deb" | sha256sum -c - >/dev/null
          timeout 180 dpkg -i /tmp/debup.deb >/dev/null 2>&1 || true
          timeout 180 apt-get install -y -f >/dev/null 2>&1
          command -v dbp >/dev/null
        ) && echo UML_DEBUP_INSTALL_OK || echo UML_DEBUP_INSTALL_FAILED
        timeout 60 dbp --json stats > /tmp/dbp-stats.json 2>/dev/null; head -c 500 /tmp/dbp-stats.json; echo
        grep -qE '"network_ok": ?true' /tmp/dbp-stats.json && echo UML_DEBUP_NETWORK_OK || echo UML_DEBUP_NETWORK_FAILED
        timeout 120 dbp --json search hello > /tmp/dbp-search.json 2>/dev/null && grep -qE '"complete": ?true' /tmp/dbp-search.json && echo UML_DEBUP_ONLINE_SEARCH_OK || echo UML_DEBUP_ONLINE_SEARCH_FAILED
        """.trimIndent()
    } else {
        "echo UML_DEBUP_NO_MEDIA"
    }
    return """
        echo UML_ONLINE_BEGIN
        export PATH=${'$'}PATH:/usr/local/bin
        timeout 180 apt-get update && echo UML_APT_UPDATE_OK || echo UML_APT_UPDATE_FAILED
        timeout 120 apt-get install -y hello >/dev/null 2>&1 && hello >/dev/null && echo UML_APT_INSTALL_HELLO_OK || echo UML_APT_INSTALL_HELLO_FAILED
        $debup
        echo UML_ONLINE_END
    """.trimIndent() + "\n"
}
