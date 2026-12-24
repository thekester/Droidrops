package com.readrops.app.more.preferences

import android.content.ClipData
import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Embedded
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import com.readrops.app.R
import com.readrops.app.util.Preference
import com.readrops.app.util.Preferences
import com.readrops.db.Database
import com.readrops.db.entities.Item
import com.readrops.db.pojo.ItemWithFeed
import com.readrops.db.queries.ItemSelectionQueryBuilder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

typealias PreferenceState<T> = Pair<T, Preference<T>>

class PreferencesScreenModel(
    database: Database,
    context: Context,
    preferences: Preferences,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
) : StateScreenModel<PreferencesScreenState>(PreferencesScreenState.Loading) {
    init {
        screenModelScope.launch(dispatcher) {
            with(preferences) {
                val flows = listOf<Flow<Any>>(
                    theme.flow,
                    backgroundSynchronization.flow,
                    scrollRead.flow,
                    hideReadFeeds.flow,
                    openLinksWith.flow,
                    timelineItemSize.flow,
                    mainFilter.flow,
                    synchAtLaunch.flow,
                    useCustomShareIntentTpl.flow,
                    customShareIntentTpl.flow,
                    swipeToLeft.flow,
                    swipeToRight.flow,
                    openVideosInYoutube.flow,
                    swipeBetweenArticles.flow,
                    maxItemsPerFeed.flow,
                    showTimelineImages.flow,
                    showTimelineSource.flow,
                    showTimelineDate.flow,
                    showTimelineReadTime.flow,
                    articleFontSize.flow,
                    feedListDensity.flow,
                    showTimelinePreview.flow,
                    twoPaneReader.flow,
                    homeScreenWidgetEnabled.flow,
                    minifluxInitialSyncBatchSize.flow,
                    monochromeArticleReader.flow,
                    useFeedColorsInArticleReader.flow,
                )

                combine(
                    flows
                ) { list ->
                    PreferencesScreenState.Loaded(
                        themePref = (list[0] as String) to theme,
                        backgroundSyncPref = (list[1] as String) to backgroundSynchronization,
                        scrollReadPref = (list[2] as Boolean) to scrollRead,
                        hideReadFeeds = (list[3] as Boolean) to hideReadFeeds,
                        openLinksWith = (list[4] as String) to openLinksWith,
                        timelineItemSize = (list[5] as String) to timelineItemSize,
                        mainFilterPref = (list[6] as String) to mainFilter,
                        syncAtLaunchPref = (list[7] as Boolean) to synchAtLaunch,
                        useCustomShareIntentTpl = (list[8] as Boolean) to useCustomShareIntentTpl,
                        customShareIntentTpl = (list[9] as String) to customShareIntentTpl,
                        swipeToLeft = (list[10] as String) to swipeToLeft,
                        swipeToRight = (list[11] as String) to swipeToRight,
                        openVideosInYoutube = (list[12] as Boolean) to openVideosInYoutube,
                        swipeBetweenArticles = (list[13] as Boolean) to swipeBetweenArticles,
                        maxItemsPerFeed = (list[14] as Int) to maxItemsPerFeed,
                        showTimelineImages = (list[15] as Boolean) to showTimelineImages,
                        showTimelineSource = (list[16] as Boolean) to showTimelineSource,
                        showTimelineDate = (list[17] as Boolean) to showTimelineDate,
                        showTimelineReadTime = (list[18] as Boolean) to showTimelineReadTime,
                        articleFontSize = (list[19] as String) to articleFontSize,
                        feedListDensity = (list[20] as String) to feedListDensity,
                        showTimelinePreview = (list[21] as Boolean) to showTimelinePreview,
                        twoPaneReader = (list[22] as Boolean) to twoPaneReader,
                        homeScreenWidgetEnabled = (list[23] as Boolean) to homeScreenWidgetEnabled,
                        minifluxInitialSyncBatchSize = (list[24] as Int) to minifluxInitialSyncBatchSize,
                        monochromeArticleReader = (list[25] as Boolean) to monochromeArticleReader,
                        useFeedColorsInArticleReader = (list[26] as Boolean) to useFeedColorsInArticleReader,
                        exampleItem = ItemWithFeed(
                            item = Item(
                                title = context.getString(R.string.example_item_title),
                                author = context.getString(R.string.example_item_author),
                                content = context.getString(R.string.example_item_content),
                                link = "https://example.org/feed1"
                            ),
                            feedName = "Example feed",
                            feedId = -1,
                            color = 0,
                            feedIconUrl = "https://example.org/icon.webp",
                            websiteUrl = "https://example.org",
                            folder = null,
                            openIn = null,
                        )
                    )
                }.collect { theme ->
                    mutableState.update { previous ->
                        (previous as? PreferencesScreenState.Loaded)?.let {
                            theme.copy(showDialog = previous.showDialog)
                        } ?: theme
                    }
                }
            }
        }
    }

    fun updateDialog(isVisible: Boolean) {
        if (mutableState.value is PreferencesScreenState.Loaded) {
            mutableState.update {
                (mutableState.value as PreferencesScreenState.Loaded).copy(
                    showDialog = isVisible
                )
            }
        }
    }
}

sealed class PreferencesScreenState {
    data object Loading : PreferencesScreenState()
    data object Error : PreferencesScreenState()

    data class Loaded(
        val themePref: PreferenceState<String>,
        val backgroundSyncPref: PreferenceState<String>,
        val scrollReadPref: PreferenceState<Boolean>,
        val hideReadFeeds: PreferenceState<Boolean>,
        val openLinksWith: PreferenceState<String>,
        val timelineItemSize: PreferenceState<String>,
        val mainFilterPref: PreferenceState<String>,
        val syncAtLaunchPref: PreferenceState<Boolean>,
        val openVideosInYoutube: PreferenceState<Boolean>,
        val swipeBetweenArticles: PreferenceState<Boolean>,
        val maxItemsPerFeed: PreferenceState<Int>,
        val showTimelineImages: PreferenceState<Boolean>,
        val showTimelineSource: PreferenceState<Boolean>,
        val showTimelineDate: PreferenceState<Boolean>,
        val showTimelineReadTime: PreferenceState<Boolean>,
        val articleFontSize: PreferenceState<String>,
        val feedListDensity: PreferenceState<String>,
        val showTimelinePreview: PreferenceState<Boolean>,
        val twoPaneReader: PreferenceState<Boolean>,
        val homeScreenWidgetEnabled: PreferenceState<Boolean>,
        val minifluxInitialSyncBatchSize: PreferenceState<Int>,
        val monochromeArticleReader: PreferenceState<Boolean>,
        val useFeedColorsInArticleReader: PreferenceState<Boolean>,
        val useCustomShareIntentTpl: PreferenceState<Boolean>,
        val customShareIntentTpl: PreferenceState<String>,
        val swipeToLeft: PreferenceState<String>,
        val swipeToRight: PreferenceState<String>,
        val exampleItem: ItemWithFeed,
        val showDialog: Boolean = false
    ) : PreferencesScreenState()

}
