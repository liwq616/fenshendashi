package top.niunaijun.blackboxa.view.update

/**
 * Semantic version comparator supporting tags like "v4.0.1", "4.0.1", "v0.4.19-beta.1".
 */
object VersionComparator {

    fun normalize(version: String?): String {
        if (version.isNullOrBlank()) return "0.0.0"
        return version.trim().removePrefix("v").removePrefix("V")
    }

    /**
     * Returns true if [remoteVersion] is strictly newer than [localVersion].
     */
    fun isNewer(remoteVersion: String?, localVersion: String?): Boolean {
        return compare(remoteVersion, localVersion) > 0
    }

    fun compare(v1: String?, v2: String?): Int {
        val clean1 = normalize(v1)
        val clean2 = normalize(v2)
        if (clean1 == clean2) return 0

        val split1 = clean1.split("-", limit = 2)
        val split2 = clean2.split("-", limit = 2)

        val nums1 = parseCoreNumbers(split1[0])
        val nums2 = parseCoreNumbers(split2[0])
        val maxLen = maxOf(nums1.size, nums2.size)
        for (i in 0 until maxLen) {
            val a = nums1.getOrElse(i) { 0 }
            val b = nums2.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }

        // Release without pre-release suffix is newer than pre-release of the same core version
        val pre1 = split1.getOrNull(1)
        val pre2 = split2.getOrNull(1)
        return when {
            pre1 == null && pre2 == null -> 0
            pre1 == null -> 1
            pre2 == null -> -1
            else -> pre1.compareTo(pre2, ignoreCase = true)
        }
    }

    private fun parseCoreNumbers(core: String): List<Int> {
        return core.split(".")
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
    }
}
