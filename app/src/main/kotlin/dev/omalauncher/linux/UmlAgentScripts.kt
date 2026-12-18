package dev.omalauncher.linux

// Use the same shims in non-interactive jobs and the existing Ghostty PTY.
// Never source an Android path, PRoot environment, token file or bwrap shim.
internal const val UML_TOOL_ENV =
    "export HOME=/root XDG_CONFIG_HOME=/root/.config XDG_DATA_HOME=/root/.local/share " +
        "XDG_CACHE_HOME=/root/.cache XDG_STATE_HOME=/root/.local/state " +
        "PATH=/root/.local/bin:/root/.local/share/mise/shims:\$PATH " +
        "MISE_NPM_PACKAGE_MANAGER=npm MISE_JOBS=1 DISABLE_AUTOUPDATER=1 " +
        "OPENCODE_DISABLE_AUTOUPDATE=1 GROK_DISABLE_AUTOUPDATER=1"

internal fun umlAgentInventory() = buildString {
    appendLine(UML_TOOL_ENV)
    for (agent in AGENTS) {
        val test = agent.own?.let { "test -f ~/${it.done}" }
            ?: "test -x ~/.local/share/mise/shims/${agent.bin} && mise which ${agent.bin} >/dev/null 2>&1"
        appendLine("if $test && command -v ${agent.bin} >/dev/null; then echo ${agent.bin}; fi")
    }
    appendLine("echo inventory-complete")
}

internal fun umlAgentScript(agent: Agent, update: Boolean = false): String = buildString {
    appendLine("set -eo pipefail")
    appendLine(UML_TOOL_ENV)
    val tool = shellQuote(agent.pkg)
    val own = agent.own
    if (!update) {
        val ready = own?.let { "test -f ~/${it.done}" } ?: "mise which ${agent.bin} >/dev/null 2>&1"
        appendLine("if $ready && command -v ${agent.bin} >/dev/null; then exit 0; fi")
    }
    // Estimate only. The package manager also has to handle ENOSPC during download.
    val mib = when {
        own != null -> 2048
        agent.node -> 768
        else -> 384
    }
    appendLine("free=\$(df -Pk /root | awk 'END {print \$4}')")
    appendLine("test \"\$free\" -ge ${mib * 1024} || { echo 'UML: need $mib MiB free (Linux)'; exit 1; }")
    appendLine("missing=''")
    val packages = mutableListOf("curl", "git", "ca-certificates", "xz-utils", "unzip", "tar")
    if (agent.bin == "mcode") packages += listOf("build-essential", "python3")
    appendLine("for pkg in ${packages.joinToString(" ")}; do")
    appendLine("  dpkg-query -W -f='${'$'}{Status}' \"\$pkg\" 2>/dev/null | grep -q 'ok installed' || missing=\"\$missing \$pkg\"")
    appendLine("done")
    appendLine("if [ -n \"\$missing\" ]; then")
    appendLine("  export DEBIAN_FRONTEND=noninteractive")
    appendLine("  apt-get -o APT::Update::Error-Mode=any update")
    appendLine("  apt-get -o DPkg::Lock::Timeout=60 install -y --no-install-recommends \$missing")
    appendLine("fi")
    appendLine("git --version")
    if (own != null) {
        appendLine(if (update) own.update else own.install)
        appendLine("test -f ~/${own.done}")
    } else {
        appendLine("if ! mise --version 2>/dev/null; then")
        appendLine("  installer=\$(mktemp)")
        appendLine("  trap 'rm -f -- \"\$installer\"' EXIT")
        appendLine("  curl --retry 2 --connect-timeout 20 -fsSL https://mise.run -o \"\$installer\"")
        appendLine("  sh \"\$installer\"")
        appendLine("  mise --version")
        appendLine("else $MISE_SELF_UPDATE; fi")
        if (agent.node) {
            appendLine("if ! (node --version && npm --version); then mise use -g node@lts; fi")
            appendLine("node --version && npm --version || exit 1")
        }
        appendLine(if (update) "mise upgrade $tool" else "mise use -g $tool")
        appendLine("mise reshim")
        appendLine("mise which ${agent.bin} >/dev/null")
    }
    appendLine("command -v ${agent.bin}")
}
