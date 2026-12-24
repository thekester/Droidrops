package com.readrops.app.more.preferences

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.koin.koinScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.readrops.app.R
import com.readrops.app.more.preferences.components.BasePreference
import com.readrops.app.more.preferences.components.CustomShareIntentTextWidget
import com.readrops.app.more.preferences.components.ListPreferenceWidget
import com.readrops.app.more.preferences.components.PreferenceHeader
import com.readrops.app.more.preferences.components.SwitchPreferenceWidget
import com.readrops.app.sync.SyncWorker
import com.readrops.app.timelime.components.SwipeAction
import com.readrops.app.util.components.AndroidScreen
import com.readrops.app.util.components.CenteredProgressIndicator
import kotlinx.coroutines.launch


class PreferencesScreen : AndroidScreen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val screenModel = koinScreenModel<PreferencesScreenModel>()

        val scrollState = rememberScrollState()
        val coroutineScope = rememberCoroutineScope()
        val snackbarHostState = remember { SnackbarHostState() }

        val state by screenModel.state.collectAsStateWithLifecycle()

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(text = stringResource(id = R.string.preferences)) },
                    navigationIcon = {
                        IconButton(
                            onClick = { navigator.pop() }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Default.ArrowBack,
                                contentDescription = stringResource(R.string.back)
                            )
                        }
                    }
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { paddingValues ->
            Box(
                modifier = Modifier.padding(paddingValues)
            ) {
                when (state) {
                    is PreferencesScreenState.Loading -> {
                        CenteredProgressIndicator()
                    }

                    else -> {
                        val loadedState = (state as PreferencesScreenState.Loaded)

                        // a lazyColumn might be necessary in the future
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(scrollState)
                        ) {
                            PreferenceHeader(text = stringResource(id = R.string.global))

                            ListPreferenceWidget(
                                preference = loadedState.themePref.second,
                                selectedKey = loadedState.themePref.first,
                                entries = mapOf(
                                    "light" to stringResource(id = R.string.light),
                                    "dark" to stringResource(id = R.string.dark),
                                    "true_black" to stringResource(id = R.string.true_black),
                                    "system" to stringResource(id = R.string.system)
                                ) + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    mapOf("dynamic" to stringResource(id = R.string.dynamic_colors))
                                } else {
                                    emptyMap()
                                },
                                title = stringResource(id = R.string.theme),
                                onValueChange = {}
                            )

                            ListPreferenceWidget(
                                preference = loadedState.backgroundSyncPref.second,
                                selectedKey = loadedState.backgroundSyncPref.first,
                                entries = mapOf(
                                    "manual" to stringResource(id = R.string.manual),
                                    "0.30" to stringResource(id = R.string.min_30),
                                    "1" to stringResource(id = R.string.hour_1),
                                    "2" to stringResource(id = R.string.hour_2),
                                    "3" to stringResource(id = R.string.hour_3),
                                    "6" to stringResource(id = R.string.hour_6),
                                    "12" to stringResource(id = R.string.hour_12),
                                    "24" to stringResource(id = R.string.every_day)
                                ),
                                title = stringResource(id = R.string.auto_synchro),
                                onValueChange = { SyncWorker.startPeriodically(context, it) }
                            )

                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                BasePreference(
                                    title = stringResource(R.string.disable_battery_optimization),
                                    subtitle = stringResource(R.string.disable_battery_optimization_subtitle),
                                    onClick = {
                                        val powerManager =
                                            context.getSystemService("power") as PowerManager
                                        val packageName = context.packageName

                                        if (!powerManager.isIgnoringBatteryOptimizations(packageName)) {
                                            @SuppressLint("BatteryLife")
                                            val intent = Intent().apply {
                                                action =
                                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                                                data = Uri.parse("package:$packageName")
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }

                                            context.startActivity(intent)
                                        } else {
                                            coroutineScope.launch {
                                                snackbarHostState.showSnackbar(context.getString(R.string.battery_optimization_already_disabled))
                                            }
                                        }
                                    }
                                )
                            }

                            PreferenceHeader(text = stringResource(id = R.string.timeline))

                            SwitchPreferenceWidget(
                                preference = loadedState.syncAtLaunchPref.second,
                                isChecked = loadedState.syncAtLaunchPref.first,
                                title = stringResource(R.string.synchronize_at_launch)
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.openVideosInYoutube.second,
                                isChecked = loadedState.openVideosInYoutube.first,
                                title = stringResource(R.string.open_videos_in_youtube)
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.swipeBetweenArticles.second,
                                isChecked = loadedState.swipeBetweenArticles.first,
                                title = stringResource(R.string.swipe_between_articles),
                                subtitle = stringResource(R.string.swipe_between_articles_subtitle)
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.twoPaneReader.second,
                                isChecked = loadedState.twoPaneReader.first,
                                title = stringResource(R.string.two_pane_reader),
                                subtitle = stringResource(R.string.two_pane_reader_subtitle)
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.homeScreenWidgetEnabled.second,
                                isChecked = loadedState.homeScreenWidgetEnabled.first,
                                title = stringResource(R.string.home_screen_widget),
                                subtitle = stringResource(R.string.home_screen_widget_subtitle),
                                onValueChanged = {
                                    com.readrops.app.widget.LatestArticlesWidget.refreshWidgets(context)
                                }
                            )

                            ListPreferenceWidget(
                                preference = loadedState.mainFilterPref.second,
                                selectedKey = loadedState.mainFilterPref.first,
                                entries = mapOf(
                                    "ALL" to stringResource(R.string.articles),
                                    "NEW" to stringResource(R.string.last_24_hours),
                                    "STARS" to stringResource(R.string.favorites)
                                ),
                                title = stringResource(R.string.default_category),
                                onValueChange = {}
                            )

                            ListPreferenceWidget(
                                preference = loadedState.timelineItemSize.second,
                                selectedKey = loadedState.timelineItemSize.first,
                                entries = mapOf(
                                    "compact" to stringResource(id = R.string.compact),
                                    "regular" to stringResource(id = R.string.regular),
                                    "large" to stringResource(id = R.string.large)
                                ),
                                title = stringResource(id = R.string.timeline_layout),
                                description = stringResource(id = R.string.timeline_layout_subtitle),
                                onValueChange = {}
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.showTimelineImages.second,
                                isChecked = loadedState.showTimelineImages.first,
                                title = stringResource(R.string.show_timeline_images),
                                subtitle = stringResource(R.string.show_timeline_images_subtitle)
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.showTimelinePreview.second,
                                isChecked = loadedState.showTimelinePreview.first,
                                title = stringResource(R.string.show_timeline_preview),
                                subtitle = stringResource(R.string.show_timeline_preview_subtitle)
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.showTimelineSource.second,
                                isChecked = loadedState.showTimelineSource.first,
                                title = stringResource(R.string.show_timeline_source),
                                subtitle = stringResource(R.string.show_timeline_source_subtitle)
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.showTimelineDate.second,
                                isChecked = loadedState.showTimelineDate.first,
                                title = stringResource(R.string.show_timeline_date)
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.showTimelineReadTime.second,
                                isChecked = loadedState.showTimelineReadTime.first,
                                title = stringResource(R.string.show_timeline_read_time)
                            )

                            ListPreferenceWidget(
                                preference = loadedState.articleFontSize.second,
                                selectedKey = loadedState.articleFontSize.first,
                                entries = mapOf(
                                    "small" to stringResource(R.string.article_font_small),
                                    "normal" to stringResource(R.string.article_font_normal),
                                    "large" to stringResource(R.string.article_font_large),
                                    "extra_large" to stringResource(R.string.article_font_extra_large)
                                ),
                                title = stringResource(R.string.article_font_size),
                                onValueChange = {}
                            )

                            PreferenceHeader(text = stringResource(R.string.article_reader))

                            SwitchPreferenceWidget(
                                preference = loadedState.monochromeArticleReader.second,
                                isChecked = loadedState.monochromeArticleReader.first,
                                title = stringResource(R.string.monochrome_article_reader),
                                subtitle = stringResource(R.string.monochrome_article_reader_subtitle)
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.useFeedColorsInArticleReader.second,
                                isChecked = loadedState.useFeedColorsInArticleReader.first,
                                title = stringResource(R.string.use_feed_colors_in_article_reader),
                                subtitle = stringResource(R.string.use_feed_colors_in_article_reader_subtitle)
                            )

                            ListPreferenceWidget(
                                preference = loadedState.feedListDensity.second,
                                selectedKey = loadedState.feedListDensity.first,
                                entries = mapOf(
                                    "comfortable" to stringResource(R.string.feed_list_comfortable),
                                    "compact" to stringResource(R.string.feed_list_compact)
                                ),
                                title = stringResource(R.string.feed_list_density),
                                onValueChange = {}
                            )

                            ListPreferenceWidget(
                                preference = loadedState.maxItemsPerFeed.second,
                                selectedKey = loadedState.maxItemsPerFeed.first,
                                entries = mapOf(
                                    250 to "250",
                                    500 to "500",
                                    1000 to "1,000",
                                    2500 to "2,500",
                                    5000 to "5,000",
                                    0 to stringResource(R.string.unlimited)
                                ),
                                title = stringResource(R.string.max_items_per_feed),
                                onValueChange = {}
                            )

                            ListPreferenceWidget(
                                preference = loadedState.minifluxInitialSyncBatchSize.second,
                                selectedKey = loadedState.minifluxInitialSyncBatchSize.first,
                                entries = mapOf(
                                    500 to "500",
                                    1000 to "1,000",
                                    2000 to "2,000",
                                    5000 to "5,000"
                                ),
                                title = stringResource(R.string.miniflux_initial_sync_batch_size),
                                description = stringResource(R.string.miniflux_initial_sync_batch_size_subtitle),
                                onValueChange = {}
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.hideReadFeeds.second,
                                isChecked = loadedState.hideReadFeeds.first,
                                title = stringResource(id = R.string.hide_feeds),
                                subtitle = stringResource(R.string.hide_feeds_subtitle)
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.scrollReadPref.second,
                                isChecked = loadedState.scrollReadPref.first,
                                title = stringResource(id = R.string.mark_items_read_on_scroll)
                            )

                            ListPreferenceWidget(
                                preference = loadedState.swipeToLeft.second,
                                selectedKey = loadedState.swipeToLeft.first,
                                entries = mapOf(
                                    SwipeAction.DISABLED.name to stringResource(R.string.disabled),
                                    SwipeAction.READ.name to stringResource(R.string.mark_read),
                                    SwipeAction.FAVORITE.name to stringResource(R.string.add_to_favorite)
                                ),
                                title = stringResource(R.string.swipe_to_left_action),
                                onValueChange = {}
                            )

                            ListPreferenceWidget(
                                preference = loadedState.swipeToRight.second,
                                selectedKey = loadedState.swipeToRight.first,
                                entries = mapOf(
                                    SwipeAction.DISABLED.name to stringResource(R.string.disabled),
                                    SwipeAction.READ.name to stringResource(R.string.mark_read),
                                    SwipeAction.FAVORITE.name to stringResource(R.string.add_to_favorite)
                                ),
                                title = stringResource(R.string.swipe_to_right_action),
                                onValueChange = {}
                            )

                            PreferenceHeader(text = stringResource(id = R.string.item_view))

                            ListPreferenceWidget(
                                preference = loadedState.openLinksWith.second,
                                selectedKey = loadedState.openLinksWith.first,
                                entries = mapOf(
                                    "navigator_view" to stringResource(id = R.string.navigator_view),
                                    "external_navigator" to stringResource(id = R.string.external_navigator)
                                ),
                                title = stringResource(id = R.string.open_items_in),
                                onValueChange = {}
                            )

                            SwitchPreferenceWidget(
                                preference = loadedState.useCustomShareIntentTpl.second,
                                isChecked = loadedState.useCustomShareIntentTpl.first,
                                title = stringResource(id = R.string.use_custom_share_intent_tpl),
                                onValueChanged = screenModel::updateDialog
                            )

                            if (loadedState.showDialog) {
                                CustomShareIntentTextWidget(
                                    preference = loadedState.customShareIntentTpl.second,
                                    template = loadedState.customShareIntentTpl.first,
                                    exampleItem = loadedState.exampleItem,
                                    onDismiss = { screenModel.updateDialog(false) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

