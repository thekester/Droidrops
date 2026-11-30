package com.readrops.app.timelime

import android.content.Context
import com.readrops.db.filters.MainFilter
import com.readrops.db.filters.QueryFilters
import com.readrops.db.filters.SubFilter

/** Keeps timeline positions across navigation and app restarts, separately by account and filter. */
internal class TimelineScrollPosition(context: Context, accountId: Int, scopeKey: String = DEFAULT_SCOPE) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val prefix = if (scopeKey == DEFAULT_SCOPE) {
        "account_${accountId}"
    } else {
        "account_${accountId}_scope_${scopeKey}"
    }
    private val indexKey = "${prefix}_index"
    private val offsetKey = "${prefix}_offset"
    private val itemIdKey = "${prefix}_item_id"

    constructor(context: Context, filters: QueryFilters) : this(
        context,
        filters.accountId,
        filters.positionStorageKey()
    )

    fun read(): Position = Position(
        itemIndex = preferences.getInt(indexKey, 0).coerceAtLeast(0),
        itemOffset = preferences.getInt(offsetKey, 0).coerceAtLeast(0),
        itemId = preferences.getInt(itemIdKey, 0).takeIf { it > 0 }
    )

    fun write(itemIndex: Int, itemOffset: Int, itemId: Int) {
        preferences.edit()
            .putInt(indexKey, itemIndex.coerceAtLeast(0))
            .putInt(offsetKey, itemOffset.coerceAtLeast(0))
            .putInt(itemIdKey, itemId)
            .apply()
    }

    fun clear() {
        preferences.edit()
            .remove(indexKey)
            .remove(offsetKey)
            .remove(itemIdKey)
            .apply()
    }

    data class Position(val itemIndex: Int, val itemOffset: Int, val itemId: Int? = null)

    private companion object {
        const val PREFERENCES_NAME = "timeline_scroll_positions"
        const val DEFAULT_SCOPE = "default"
    }
}

internal fun TimelineScrollPosition.Position.resolveIndex(orderedItemIds: List<Int>): Int {
    if (orderedItemIds.isEmpty()) return 0

    val indexById = itemId?.let(orderedItemIds::indexOf)?.takeIf { it >= 0 }
    return indexById ?: itemIndex.coerceIn(0, orderedItemIds.lastIndex)
}

internal fun QueryFilters.isDefaultTimelinePositionScope(): Boolean =
    mainFilter == MainFilter.ALL &&
        subFilter == SubFilter.ALL &&
        feedId == 0 && folderId == 0 && tagId == 0 &&
        searchQuery.isBlank() && !recentlyReadOnly

/** Recently opened item IDs keep read articles visible without changing the active list filter. */
internal fun QueryFilters.positionResetKey(): QueryFilters = copy(recentlyReadItemIds = emptyList())

/** Stable per-filter key for retaining a list position across article navigation and refreshes. */
internal fun QueryFilters.positionStorageKey(): String {
    if (isDefaultTimelinePositionScope()) return "default"

    val scope = copy(recentlyReadItemIds = emptyList()).let {
        listOf(
            it.mainFilter.name,
            it.subFilter.name,
            it.feedId,
            it.folderId,
            it.tagId,
            it.orderField.name,
            it.orderType.name,
            it.showReadItems,
            it.recentlyReadOnly,
            it.searchQuery
        ).joinToString("|")
    }
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(scope.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { byte -> "%02x".format(byte) }
}
