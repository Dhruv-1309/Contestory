package com.example.contesttracker.update

/**
 * Compares semantic version strings such as "1.0.0", "v1.2.3-beta", "2.0.0-alpha.1".
 *
 * Ordering rules (highest → lowest):
 *   stable (no pre-release label) > beta > alpha > any other label
 *
 * Never uses string comparison on whole version tags.
 */
object VersionComparator {

    data class ParsedVersion(
        val major: Int,
        val minor: Int,
        val patch: Int,
        /** null = stable; non-null = pre-release label such as "beta", "alpha.1" */
        val preRelease: String?
    ) : Comparable<ParsedVersion> {

        override fun compareTo(other: ParsedVersion): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            if (patch != other.patch) return patch.compareTo(other.patch)

            // Stable release beats any pre-release; compare dot-separated pre-release labels per SemVer 2.0.0
            return when {
                preRelease == null && other.preRelease == null -> 0
                preRelease == null -> 1           // this is stable, other is pre-release
                other.preRelease == null -> -1    // other is stable, this is pre-release
                else -> comparePreRelease(preRelease, other.preRelease)
            }
        }

        private fun comparePreRelease(a: String, b: String): Int {
            val aParts = a.split('.')
            val bParts = b.split('.')
            val len = minOf(aParts.size, bParts.size)
            for (i in 0 until len) {
                val ai = aParts[i]
                val bi = bParts[i]
                if (ai == bi) continue
                val an = ai.toIntOrNull()
                val bn = bi.toIntOrNull()
                return when {
                    an != null && bn != null -> an.compareTo(bn)
                    an != null -> -1 // numeric identifiers have lower precedence than non-numeric
                    bn != null -> 1
                    else -> ai.compareTo(bi)
                }
            }
            return aParts.size.compareTo(bParts.size)
        }
    }

    /**
     * Parses a version string into a [ParsedVersion].
     * Accepts formats: "1.0", "1.0.0", "v1.2.3", "v2.0.0-beta", "v1.3.0-beta.2"
     * Returns null if the string cannot be parsed cleanly.
     */
    fun parse(version: String): ParsedVersion? {
        val clean = version.trimStart('v', 'V').ifBlank { return null }
        val withoutBuild = clean.substringBefore('+')
        val dashIndex = withoutBuild.indexOf('-')
        val versionPart = if (dashIndex >= 0) withoutBuild.substring(0, dashIndex) else withoutBuild
        val preRelease = if (dashIndex >= 0) withoutBuild.substring(dashIndex + 1) else null

        val rawParts = versionPart.split(".")
        if (rawParts.isEmpty() || rawParts.size > 4) return null
        val numbers = rawParts.map { it.toIntOrNull() ?: return null }
        if (numbers.any { it < 0 }) return null

        return ParsedVersion(
            major      = numbers[0],
            minor      = numbers.getOrElse(1) { 0 },
            patch      = numbers.getOrElse(2) { 0 },
            preRelease = preRelease?.takeIf { it.isNotBlank() }
        )
    }

    /**
     * Returns true if [latestVersion] is strictly newer than [currentVersion].
     * If either string cannot be parsed, returns false (safe default — no spurious update prompts).
     */
    fun isNewerVersion(currentVersion: String, latestVersion: String): Boolean {
        val current = parse(currentVersion) ?: return false
        val latest  = parse(latestVersion)  ?: return false
        return latest > current
    }
}
