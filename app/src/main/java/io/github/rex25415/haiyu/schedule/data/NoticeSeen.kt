package io.github.rex25415.haiyu.schedule.data

/**
 * Pure local helpers for tracking which official notice URLs the user has already seen.
 *
 * The first successful feed (no non-blank seen history yet) is treated as a baseline so a
 * fresh install does not mark every historical notice as brand new. After that baseline,
 * newly appearing URLs are reported until they are marked read.
 */
object NoticeSeen {
    const val MAX_SEEN_KEYS = 200

    fun hasSeenHistory(seenKeys: Collection<String>): Boolean =
        seenKeys.any { it.isNotBlank() }

    /** Trimmed, non-blank, de-duplicated URLs in the order they appear in the feed. */
    fun noticeUrls(notices: List<CampusNoticeItem>): List<String> =
        notices.asSequence()
            .map { it.url.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()

    /**
     * URL keys present in [notices] but absent from [seenKeys].
     * Returns empty while no non-blank seen history exists (the first feed establishes a baseline).
     */
    fun newNoticeKeys(
        notices: List<CampusNoticeItem>,
        seenKeys: Collection<String>
    ): List<String> {
        val seen = seenKeys.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toHashSet()
        if (seen.isEmpty()) return emptyList()
        return noticeUrls(notices).filterNot { it in seen }
    }

    fun newNoticeKeys(
        feed: CampusOfficialFeed?,
        seenKeys: Collection<String>
    ): List<String> = newNoticeKeys(feed?.notices.orEmpty(), seenKeys)

    fun newNoticeCount(
        feed: CampusOfficialFeed?,
        seenKeys: Collection<String>
    ): Int = newNoticeKeys(feed, seenKeys).size

    /**
     * Record the currently visible notice URLs as seen. The newest URLs are placed first so
     * older keys fall off first when [maxKeys] is reached. Duplicates and blank entries are ignored.
     */
    fun mergeSeenKeys(
        existingKeys: Collection<String>,
        newlySeenKeys: Collection<String>,
        maxKeys: Int = MAX_SEEN_KEYS
    ): List<String> {
        val safeMax = maxKeys.coerceAtLeast(1)
        val fresh = LinkedHashSet<String>()
        newlySeenKeys.forEach { raw ->
            val key = raw.trim()
            if (key.isNotEmpty() && fresh.size < safeMax) fresh.add(key)
        }
        val merged = LinkedHashSet<String>(fresh)
        existingKeys.forEach { raw ->
            val key = raw.trim()
            if (key.isNotEmpty() && merged.size < safeMax) merged.add(key)
        }
        return merged.toList()
    }
}
