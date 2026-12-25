package com.readrops.app.item

/** Only IDs are retained for the session, even for a very large timeline. */
data class ReaderPages(val ids: List<Int>, val initialPage: Int)

internal fun readerPages(ids: List<Int>, selectedId: Int): ReaderPages {
    val index = ids.indexOf(selectedId)
    // A sync or a time filter may have moved the selected article out of the list.
    // Open that article directly instead of marking an unrelated neighbour as read.
    return if (index < 0) ReaderPages(listOf(selectedId), 0) else ReaderPages(ids, index)
}
