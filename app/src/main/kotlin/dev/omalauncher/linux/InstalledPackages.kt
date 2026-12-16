package dev.omalauncher.linux

internal enum class SourceProvenance {
    All,
    Apt,
    Debup,
}

internal fun shouldBrowseCatalog(
    installedOnly: Boolean,
    query: String,
    tabIsDebup: Boolean,
): Boolean = !installedOnly && query.isBlank() && tabIsDebup

internal fun filterByProvenance(
    packages: List<Package>,
    provenance: SourceProvenance,
): List<Package> =
    when (provenance) {
        SourceProvenance.All -> packages
        SourceProvenance.Apt -> packages.filter { it.debupRepo == null }
        SourceProvenance.Debup -> packages.filter { it.debupRepo != null }
    }

internal fun matchesInstalledQuery(
    pkg: Package,
    query: String,
): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    val needle = q.lowercase()
    return pkg.name.lowercase().contains(needle) ||
        pkg.description.lowercase().contains(needle) ||
        pkg.repo?.lowercase()?.contains(needle) == true ||
        pkg.debupRepo?.lowercase()?.contains(needle) == true
}
