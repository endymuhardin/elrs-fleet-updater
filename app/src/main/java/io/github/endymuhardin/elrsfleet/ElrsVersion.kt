package io.github.endymuhardin.elrsfleet

import org.json.JSONException
import org.json.JSONObject

/** A stable ELRS release. */
data class ElrsVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<ElrsVersion> {

    override fun compareTo(other: ElrsVersion): Int =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val PATTERN = Regex("""(\d+)\.(\d+)\.(\d+)""")

        /** Null for anything that is not a stable release, such as a release candidate or a custom build. */
        fun parseStable(text: String): ElrsVersion? {
            val (major, minor, patch) = PATTERN.matchEntire(text)?.destructured ?: return null
            return ElrsVersion(major.toInt(), minor.toInt(), patch.toInt())
        }
    }
}

/** A release and the commit hash its files are published under. */
data class ElrsRelease(val version: ElrsVersion, val hash: String)

object ReleaseIndex {
    /** Flashing 3.x onto a 4.x device resets its stored settings, so 3.x is never offered. */
    private val OLDEST_OFFERED = ElrsVersion(4, 0, 0)

    /** Stable releases that can be installed, newest first. */
    fun parse(body: String): List<ElrsRelease> {
        val releases = try {
            val tags = JSONObject(body).getJSONObject("tags")
            tags.keys().asSequence().mapNotNull { tag ->
                ElrsVersion.parseStable(tag)?.let { ElrsRelease(it, tags.getString(tag)) }
            }.toList()
        } catch (e: JSONException) {
            throw ReleaseIndexException("The ELRS release list has an unexpected format", e)
        }
        val supported = releases.filter { it.version >= OLDEST_OFFERED }.sortedByDescending { it.version }
        if (supported.isEmpty()) throw ReleaseIndexException("The ELRS release list has no supported release")
        return supported
    }
}

class ReleaseIndexException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Newest release known to store settings in the same format as 4.0.0 (TX 8, RX 11). See docs/design.md. */
private val NEWEST_WITH_KNOWN_FORMAT = ElrsVersion(4, 1, 0)

/** An older release resets settings stored in a newer format. */
fun checkDowngrade(deviceVersion: String) {
    val current = ElrsVersion.parseStable(deviceVersion)
    if (current == null || current > NEWEST_WITH_KNOWN_FORMAT) {
        throw NotSupportedException("Going back from $deviceVersion could reset this device's settings.")
    }
}

enum class VersionChange { SAME, UPGRADE, DOWNGRADE, UNKNOWN }

/** UNKNOWN when the device runs something other than a stable release. */
fun versionChange(deviceVersion: String, selected: ElrsVersion): VersionChange {
    val current = ElrsVersion.parseStable(deviceVersion) ?: return VersionChange.UNKNOWN
    return when {
        current == selected -> VersionChange.SAME
        current < selected -> VersionChange.UPGRADE
        else -> VersionChange.DOWNGRADE
    }
}
