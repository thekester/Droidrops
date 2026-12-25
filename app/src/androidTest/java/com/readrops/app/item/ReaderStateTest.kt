package com.readrops.app.item

import cafe.adriel.voyager.core.model.screenModelScope
import com.readrops.app.testutil.ReadropsTestRule
import com.readrops.db.Database
import com.readrops.db.entities.Feed
import com.readrops.db.entities.Item
import com.readrops.db.entities.ItemState as RemoteItemState
import com.readrops.db.entities.account.Account
import com.readrops.db.entities.account.AccountType
import com.readrops.db.filters.OrderField
import com.readrops.db.filters.OrderType
import com.readrops.db.filters.QueryFilters
import com.readrops.db.queries.ItemsQueryBuilder
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ReaderStateTest {
    @get:Rule val rule = ReadropsTestRule()

    @Test
    fun localReadingKeepsArticleAndManualChanges() = exerciseReader(AccountType.LOCAL)

    @Test
    fun freshRssReadingKeepsArticleAndQueuesOnlyOutstandingChanges() = exerciseReader(AccountType.FRESHRSS)

    private fun exerciseReader(type: AccountType) = runBlocking {
        val db = rule.koin.get<Database>()
        val account = Account(type = type, url = "https://example.org/greader", writeToken = "test")
        val accountId = db.accountDao().insert(account).toInt()
        val feedId = db.feedDao().insert(Feed(name = "Reader", url = "https://example.org", accountId = accountId)).toInt()
        val ids = db.itemDao().insert((1..55).map {
            Item(feedId = feedId, title = "Title $it", content = "Body $it", remoteId = "id-$it")
        }).map(Long::toInt)
        if (account.config.useSeparateState) {
            db.itemStateDao().insert((1..55).map {
                RemoteItemState(remoteId = "id-$it", accountId = accountId)
            })
        }
        val filters = QueryFilters(
            accountId = accountId, showReadItems = false,
            orderField = OrderField.ID, orderType = OrderType.ASC
        )
        val id = ids[49]
        val model = ItemScreenModel(id, 49, filters, db, rule.koin.get())
        try {
            withTimeout(10000) {
                val pages = requireNotNull(model.state.first { it.pages != null || it.openFailed }.pages)
                assertEquals(ids, pages.ids)
                val page = model.article(id)
                val loaded = page.filterIsInstance<ReaderArticle.Loaded>()
                val original = loaded.first().row
                model.onArticleSettled(original)
                val read = loaded.first { it.row.isRead }.row
                assertEquals("Body 50", read.item.text)
                val unreadQuery = ItemsQueryBuilder.buildItemIdsQuery(filters, account.config.useSeparateState)
                assertFalse(id in db.itemDao().selectItemIds(unreadQuery))
                assertSame(pages, model.state.value.pages)
                val next = (model.article(pages.ids[50]).first() as ReaderArticle.Loaded).row
                assertEquals("Body 51", next.item.text)
                assertFalse(next.isRead)

                model.setItemStarState(read.item, true)
                val starred = loaded.first { it.row.isStarred }.row
                model.setItemReadState(starred.item, false)
                val unread = loaded.first { !it.row.isRead }.row
                model.onArticleSettled(unread)
                assertTrue(unread.isStarred)
                assertTrue(id in db.itemDao().selectItemIds(unreadQuery))
                if (account.config.useSeparateState) {
                    val change = db.itemStateChangeDao().selectItemStateChange(id)
                    assertTrue(change.starChange)
                    assertFalse(change.readChange)
                }
                db.itemDao().deleteByIds(listOf(id))
                assertEquals(ReaderArticle.Unavailable, page.first())
            }
        } finally {
            // Models created outside a Navigator share the Voyager fallback scope.
            model.screenModelScope.coroutineContext.cancelChildren()
            db.close()
        }
    }
}
