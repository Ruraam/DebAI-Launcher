package dev.omalauncher.widgets

import dev.omalauncher.linux.shellQuote

internal object DependencyCheck {
    class Missing(
        val packages: Set<String>,
        val programs: Set<String>,
    )

    /** Linux dpkg-query prints a package's status abbreviation; anything but ii is missing. Names come from widget files: quoted. */
    fun script(
        packages: Collection<String>,
        programs: Collection<String>,
    ): String =
        (if (packages.isEmpty()) "" else "for p in ${packages.joinToString(" ") { shellQuote(it) }}; do dpkg-query -W -f='\${db:Status-Abbrev}' \"\$p\" 2>/dev/null | grep -q '^ii' || echo \"pkg \$p\"; done; ") +
            (if (programs.isEmpty()) "" else "for c in ${programs.joinToString(" ") { shellQuote(it) }}; do command -v \"\$c\" >/dev/null || echo \"bin \$c\"; done; ") +
            "true"

    fun parse(out: String): Missing {
        val lines = out.lines().map { it.trim() }
        return Missing(
            lines.filter { it.startsWith("pkg ") }.map { it.removePrefix("pkg ") }.toSet(),
            lines.filter { it.startsWith("bin ") }.map { it.removePrefix("bin ") }.toSet(),
        )
    }
}
