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

internal fun umlGuestInitScript(
    okMarker: String = "UML_GUEST_INIT_OK",
    bootMode: UmlBootMode = UmlBootMode.Shell,
): String {
    if (bootMode == UmlBootMode.Systemd) {
        val failedMarker = okMarker.replace("OK", "FAILED")
        return """
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
            prepare_systemd() (
              set -e
              test -r /proc/self/mounts || mount -t proc proc /proc
              grep -q ' /dev devtmpfs ' /proc/self/mounts || mount -t devtmpfs devtmpfs /dev
              grep -q ' /sys sysfs ' /proc/self/mounts || mount -t sysfs sysfs /sys
              mkdir -p /dev/pts /dev/shm /run
              grep -q ' /dev/pts devpts ' /proc/self/mounts || mount -t devpts devpts /dev/pts
              grep -q ' /dev/shm tmpfs ' /proc/self/mounts || mount -t tmpfs tmpfs /dev/shm
              grep -q ' /run tmpfs ' /proc/self/mounts || mount -t tmpfs tmpfs /run
            )
            prepare_systemd
            if test "${'$'}?" = 0; then
              cat /proc/mounts
              echo $okMarker
              exec /usr/lib/systemd/systemd
            else
              echo $failedMarker
            fi
        """.trimIndent() + "\n"
    }
    val failedMarker = okMarker.replace("OK", "FAILED")
    return """
        export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
        prepare_debian() (
          set -e
          test -r /proc/self/mounts || mount -t proc proc /proc
          grep -q ' /dev devtmpfs ' /proc/self/mounts || mount -t devtmpfs devtmpfs /dev
          grep -q ' /sys sysfs ' /proc/self/mounts || mount -t sysfs sysfs /sys
          v=$(dpkg-query -W -f='${'$'}{db:Status-Status} ${'$'}{Version}' debai-uml-init 2>/dev/null || :)
          if ! test "${'$'}{v%% *}" = installed || ! dpkg --compare-versions "${'$'}{v#* }" ge 0.1.1 || ! test -x /usr/lib/debai/uml-init; then
            deb=$(mktemp --suffix=.deb)
            trap 'rm -f "${'$'}deb"' EXIT
            cat /dev/ubdd > "${'$'}deb"
            dpkg -i "${'$'}deb" </dev/null
          fi
          /usr/lib/debai/uml-init
        )
        prepare_debian
        if test "${'$'}?" = 0; then
          cat /proc/mounts
          echo $okMarker
        else
          echo $failedMarker
        fi
    """.trimIndent() + "\n"
}

internal fun umlSupervisorDiscoveryLine(): String =
    "dev=; cons=\$(readlink /sys/class/tty/console); for d in /sys/class/tty/ttyS*; do [ -e \"\$d\" ] || continue; " +
        "n=\$(basename \$d); [ \"\$n\" = \"\$cons\" ] && continue; " +
        "if [ ! -e \"/dev/\$n\" ]; then mm=\$(cat \$d/dev); mknod /dev/\$n c \${mm%*:*} \${mm#*:} 2>/dev/null; fi; " +
        "[ -e \"/dev/\$n\" ] && dev=\$n && break; done; echo UML_SUPERVISOR_DEVICE=\${dev:+/dev/\$dev}"

internal fun probeSupervisorDisk(dir: File, deb: ByteArray): File = probePackageDisk(File(dir, "supervisor.ubd"), deb)

internal fun probePackageDisk(block: File, deb: ByteArray): File {
    RandomAccessFile(block, "rw").use { output ->
        output.setLength(0)
        output.write(deb)
        output.setLength((deb.size + 511L) / 512 * 512)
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
        /usr/lib/debai/uml-check-dev || echo UML_DEV_CHECK_FAILED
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
            timeout 6 getent ahostsv4 deb.debian.org && echo UML_DNS_OK || echo UML_DNS_FAILED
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

private fun dnsQueryScript(server: String, ok: String, failed: String): String = """
    timeout 8 perl -e '
        use Socket;
        socket(my ${'$'}s, AF_INET, SOCK_DGRAM, 0) or die "socket ${'$'}!";
        ${'$'}SIG{ALRM} = sub { die "timeout\n" }; alarm(4);
        connect(${'$'}s, Socket::pack_sockaddr_in(53, inet_aton("$server"))) or die "connect ${'$'}!";
        my ${'$'}qname = join("", map { chr(length(${'$'}_)) . ${'$'}_ } split(/\./, "deb.debian.org")) . "\0";
        send(${'$'}s, pack("n6", 0x53aa, 0x0100, 1, 0, 0, 0) . ${'$'}qname . pack("n2", 1, 1), 0) or die "send ${'$'}!";
        my ${'$'}resp; recv(${'$'}s, ${'$'}resp, 1500, 0) or die "recv ${'$'}!";
        alarm(0);
        my ${'$'}flags = unpack("n", substr(${'$'}resp, 2, 2));
        my ${'$'}an = unpack("n", substr(${'$'}resp, 6, 2));
        die "bad answer" unless (${'$'}flags & 0xf) == 0 && ${'$'}an > 0;
    ' && echo $ok || echo $failed
""".trimIndent()

internal fun umlNetConfigScript(net: UmlNetConfig, diagnostics: Boolean = true): String {
    val dns4 = net.dns4?.let { "printf '%s\\n' 'nameserver $it' > /etc/resolv.conf\n" } ?: ""
    val dns6 = net.dns6?.let { "printf '%s\\n' 'nameserver $it' >> /etc/resolv.conf\n" } ?: ""
    val dns6Check = if (net.dns6 != null || net.dns4 != null) {
        """
        timeout 10 getent ahostsv6 deb.debian.org && echo UML_DNS6_OK || echo UML_DNS6_FAILED
        """.trimIndent()
    } else {
        "echo UML_DNS6_NO_SERVER"
    }
    val dnsDirect = net.dns4?.let { dnsQueryScript(it, "UML_DNS_DIRECT_OK", "UML_DNS_DIRECT_FAILED") }
        ?: "echo UML_DNS_DIRECT_SKIPPED"
    return """
        echo UML_NET_BEGIN
        if command -v ip >/dev/null 2>&1; then
          ip link set vec0 up && ip addr add 10.0.2.15/24 dev vec0 && ip route add default via 10.0.2.2 dev vec0 && echo UML_NET_V4_CONFIG_IP_OK && echo UML_NET_V4_CONFIG_OK || echo UML_NET_V4_CONFIG_FAILED
          ip -6 addr add fd00::2/64 dev vec0 && echo UML_IPV6_ADDR_IP_OK && echo UML_IPV6_ADDR_OK || echo UML_IPV6_ADDR_FAILED
          ip -6 route add default via fe80::1 dev vec0 && echo UML_IPV6_ROUTE_STATIC_OK || echo UML_IPV6_ROUTE_STATIC_FAILED
        else
          perl -e '
            use Socket;
            socket(my ${'$'}s, AF_INET, SOCK_DGRAM, 0) or die "socket ${'$'}!";
            sub addr_req { my (${'$'}name, ${'$'}packed) = @_; my ${'$'}r = "\0" x 48; substr(${'$'}r, 0, 16) = pack("a16", ${'$'}name); substr(${'$'}r, 16, 16) = ${'$'}packed; ${'$'}r }
            my ${'$'}get = ("\0" x 48); substr(${'$'}get, 0, 16) = pack("a16", "vec0");
            ioctl(${'$'}s, 0x8913, ${'$'}get) or die "flags ${'$'}!";
            my ${'$'}flags = unpack("v", substr(${'$'}get, 16, 2));
            my ${'$'}a = addr_req("vec0", Socket::pack_sockaddr_in(0, inet_aton("10.0.2.15"))); ioctl(${'$'}s, 0x8916, ${'$'}a) or die "addr ${'$'}!";
            my ${'$'}m = addr_req("vec0", Socket::pack_sockaddr_in(0, inet_aton("255.255.255.0"))); ioctl(${'$'}s, 0x891c, ${'$'}m) or die "mask ${'$'}!";
            my ${'$'}set = ("\0" x 48); substr(${'$'}set, 0, 16) = pack("a16", "vec0"); substr(${'$'}set, 16, 2) = pack("v", ${'$'}flags | 1);
            ioctl(${'$'}s, 0x8914, ${'$'}set) or die "up ${'$'}!";
            my ${'$'}route = "\0" x 144;
            substr(${'$'}route, 8, 16) = Socket::pack_sockaddr_in(0, inet_aton("0.0.0.0"));
            substr(${'$'}route, 24, 16) = Socket::pack_sockaddr_in(0, inet_aton("10.0.2.2"));
            substr(${'$'}route, 40, 16) = Socket::pack_sockaddr_in(0, inet_aton("0.0.0.0"));
            substr(${'$'}route, 56, 2) = pack("v", 3);
            ioctl(${'$'}s, 0x890b, ${'$'}route) or die "route ${'$'}!";
          ' && echo UML_NET_V4_CONFIG_PERL_OK && echo UML_NET_V4_CONFIG_OK || echo UML_NET_V4_CONFIG_FAILED
          perl -e '
            use Socket;
            socket(my ${'$'}s4, AF_INET, SOCK_DGRAM, 0) or die "socket4 ${'$'}!";
            my ${'$'}idxreq = ("\0" x 48); substr(${'$'}idxreq, 0, 16) = pack("a16", "vec0");
            ioctl(${'$'}s4, 0x8933, ${'$'}idxreq) or die "ifindex ${'$'}!";
            my ${'$'}idx = unpack("l", substr(${'$'}idxreq, 16, 4));
            my ${'$'}get = ("\0" x 48); substr(${'$'}get, 0, 16) = pack("a16", "vec0");
            ioctl(${'$'}s4, 0x8913, ${'$'}get) or die "flags ${'$'}!";
            my ${'$'}flags = unpack("v", substr(${'$'}get, 16, 2));
            my ${'$'}set = ("\0" x 48); substr(${'$'}set, 0, 16) = pack("a16", "vec0"); substr(${'$'}set, 16, 2) = pack("v", ${'$'}flags | 1);
            ioctl(${'$'}s4, 0x8914, ${'$'}set) or die "up ${'$'}!";
            socket(my ${'$'}s6, AF_INET6, SOCK_DGRAM, 0) or die "socket6 ${'$'}!";
            my ${'$'}r6 = ("\0" x 24);
            substr(${'$'}r6, 0, 16) = Socket::inet_pton(AF_INET6, "fd00::2");
            substr(${'$'}r6, 16, 4) = pack("I", 64);
            substr(${'$'}r6, 20, 4) = pack("l", ${'$'}idx);
            ioctl(${'$'}s6, 0x8916, ${'$'}r6) or die "addr6 ${'$'}!";
          ' && echo UML_IPV6_ADDR_OK || echo UML_IPV6_ADDR_FAILED
        fi
        $dns4
        ${if (diagnostics) "" else "$dns6\nexit 0"}
        cat /etc/resolv.conf
        cat /proc/net/dev
        cat /proc/net/route
        echo 2 > /proc/sys/net/ipv6/conf/vec0/accept_ra 2>/dev/null; cat /proc/sys/net/ipv6/conf/vec0/accept_ra
        for i in 1 2 3 4 5; do grep -q '^00000000000000000000000000000000 00' /proc/net/ipv6_route && break; sleep 1; done
        awk '$2 == "00" && $10 == "vec0" { found = 1 } END { exit !found }' /proc/net/ipv6_route && echo UML_IPV6_ROUTE_OK || echo UML_IPV6_ROUTE_FAILED
        cat /proc/net/ipv6_route
        cat /proc/net/if_inet6
        command -v ip >/dev/null 2>&1 && ip -6 addr show dev vec0 || true
        dad_ok=0; dad_failed=0
        for i in ${'$'}(seq 1 20); do line=${'$'}(awk '$2 == "vec0" && $1 == "fd00000000000000000000000000000002" { print $4 }' /proc/net/if_inet6); if [ -z "${'$'}line" ]; then dad_failed=1; break; fi; flags=${'$'}((0x${'$'}line)); if [ ${'$'}((flags & 8)) -ne 0 ]; then dad_failed=1; break; fi; if [ ${'$'}((flags & 64)) -eq 0 ]; then dad_ok=1; break; fi; sleep 0.5; done
        if [ ${'$'}dad_ok = 1 ]; then echo UML_IPV6_DAD_OK; elif [ ${'$'}dad_failed = 1 ]; then echo UML_IPV6_DAD_FAILED; else echo UML_IPV6_DAD_TIMEOUT; fi
        if [ ${'$'}dad_failed = 1 ] && command -v ip >/dev/null 2>&1; then ip -6 addr del fd00::2/64 dev vec0 2>/dev/null; ip -6 addr add fd00::2/64 dev vec0 nodad && echo UML_IPV6_ADDR_NODAD_OK || echo UML_IPV6_ADDR_NODAD_FAILED; fi
        command -v ip >/dev/null 2>&1 && ip -6 route get 2606:4700:4700::1111 || true
        command -v ip >/dev/null 2>&1 && ip -6 neigh show dev vec0 || true
        dmesg 2>/dev/null | grep -iE 'ndisc|dad|addrconf' | tail -5 || true
        $dns6
        $dnsDirect
        timeout 8 perl -MIO::Socket::INET -e 'my ${'$'}s = IO::Socket::INET->new(PeerAddr => "1.1.1.1", PeerPort => 443, Proto => "tcp", Timeout => 5); die "connect ${'$'}!" unless ${'$'}s' && echo UML_IPV4_DIRECT_TCP_OK || echo UML_IPV4_DIRECT_TCP_FAILED
        timeout 8 perl -e '
            use Socket;
            socket(my ${'$'}s, AF_INET6, SOCK_STREAM, 0) or die "socket ${'$'}!";
            ${'$'}SIG{ALRM} = sub { die "timeout\n" }; alarm(5);
            my ${'$'}addr6 = Socket::inet_pton(AF_INET6, "2606:4700:4700::1111");
            connect(${'$'}s, Socket::pack_sockaddr_in6(443, ${'$'}addr6)) or die "connect ${'$'}!";
            alarm(0);
        ' && echo UML_IPV6_DIRECT_TCP_OK || echo UML_IPV6_DIRECT_TCP_FAILED
        $dns6Check
        timeout 15 curl -q -6fsS -o /dev/null https://deb.debian.org/debian/dists/trixie/InRelease && echo UML_HTTPS6_OK || echo UML_HTTPS6_FAILED
        echo UML_NET_END
    """.trimIndent() + "\n"
}

internal fun umlOnlineScript(hasPackage: Boolean): String {
    val debupLocal = if (hasPackage) {
        """
        (
          set -e
          head -c $DEBUP_BYTES /dev/ubdb > /tmp/debup.deb
          echo "$DEBUP_SHA  /tmp/debup.deb" | sha256sum -c - >/dev/null
          timeout 180 dpkg -i /tmp/debup.deb >/dev/null 2>&1 || true
          timeout 180 apt-get install -y -f >/dev/null 2>&1
          command -v dbp >/dev/null
        ) && echo UML_DEBUP_INSTALL_OK || echo UML_DEBUP_INSTALL_FAILED
        """.trimIndent()
    } else {
        "echo UML_DEBUP_NO_MEDIA"
    }
    return """
        echo UML_ONLINE_BEGIN
        export PATH=${'$'}PATH:/usr/local/bin
        if dpkg-query -W debup >/dev/null 2>&1; then dpkg-query -W debup; echo UML_DEBUP_PERSISTED_OK; else echo UML_DEBUP_NOT_INSTALLED; fi
        ready=0
        if grep -q '^[^[:space:]]*[[:space:]]00000000[[:space:]]' /proc/net/route && timeout 10 getent ahostsv4 deb.debian.org >/dev/null && timeout 15 curl -q -4fsS -o /dev/null https://deb.debian.org/debian/dists/trixie/InRelease; then ready=1; echo UML_NET_READY_OK; else echo UML_NET_NOT_READY; fi
        aptok=0
        if [ ${'$'}ready = 1 ]; then timeout 180 apt-get -o APT::Update::Error-Mode=any update && aptok=1 && echo UML_APT_UPDATE_OK || echo UML_APT_UPDATE_FAILED; else echo UML_APT_UPDATE_SKIPPED; fi
        if [ ${'$'}aptok = 1 ]; then timeout 180 apt-get install -y iproute2 hello >/dev/null 2>&1 && hello >/dev/null && echo UML_APT_INSTALL_HELLO_OK || echo UML_APT_INSTALL_HELLO_FAILED; command -v ip >/dev/null && echo UML_IPROUTE2_OK || echo UML_IPROUTE2_FAILED; else echo UML_APT_INSTALL_HELLO_SKIPPED; echo UML_IPROUTE2_SKIPPED; fi
        $debupLocal
        if [ ${'$'}ready = 1 ]; then timeout 60 dbp --json stats > /tmp/dbp-stats.json 2>/dev/null; head -c 500 /tmp/dbp-stats.json; echo; grep -qE '"network_ok": ?true' /tmp/dbp-stats.json && echo UML_DEBUP_NETWORK_OK || echo UML_DEBUP_NETWORK_FAILED; timeout 120 dbp --json search hello > /tmp/dbp-search.json 2>/dev/null && grep -qE '"complete": ?true' /tmp/dbp-search.json && echo UML_DEBUP_ONLINE_SEARCH_OK || echo UML_DEBUP_ONLINE_SEARCH_FAILED; else echo UML_DEBUP_NETWORK_SKIPPED; echo UML_DEBUP_ONLINE_SEARCH_SKIPPED; fi
        echo UML_ONLINE_END
    """.trimIndent() + "\n"
}
