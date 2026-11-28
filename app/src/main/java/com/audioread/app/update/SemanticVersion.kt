package com.audioread.app.update

data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null
) : Comparable<SemanticVersion> {

    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        val a = preRelease
        val b = other.preRelease
        return when {
            a == null && b == null -> 0
            a == null -> 1 // release > pre-release
            b == null -> -1
            else -> comparePreRelease(a, b)
        }
    }

    private fun comparePreRelease(a: String, b: String): Int {
        val partsA = a.split('.')
        val partsB = b.split('.')
        val max = maxOf(partsA.size, partsB.size)
        for (i in 0 until max) {
            val pa = partsA.getOrNull(i) ?: return -1
            val pb = partsB.getOrNull(i) ?: return 1
            val numA = pa.toIntOrNull()
            val numB = pb.toIntOrNull()
            val cmp = when {
                numA != null && numB != null -> numA.compareTo(numB)
                numA != null -> -1 // numeric identifiers have lower precedence than non-numeric
                numB != null -> 1
                else -> pa.compareTo(pb, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    companion object {
        private val semverRegex = Regex("""^v?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:-([0-9A-Za-z.\-]+))?(?:\+.*)?$""")

        fun parse(raw: String): SemanticVersion? {
            val trimmed = raw.trim()
            val m = semverRegex.matchEntire(trimmed) ?: return null
            val major = m.groupValues[1].toIntOrNull() ?: return null
            val minor = m.groupValues[2].toIntOrNull() ?: 0
            val patch = m.groupValues[3].toIntOrNull() ?: 0
            val pre = m.groupValues[4].takeIf { it.isNotBlank() }
            return SemanticVersion(major, minor, patch, pre)
        }

        fun isNewer(remote: String, current: String): Boolean {
            val r = parse(remote) ?: return false
            val c = parse(current) ?: return false
            return r > c
        }
    }
}
