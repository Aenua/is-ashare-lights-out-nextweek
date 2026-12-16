package com.aenua.lightsout.xr.ui.windows

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.aenua.lightsout.xr.model.NewsArticleItem
import com.aenua.lightsout.xr.model.NewsFeedState
import com.aenua.lightsout.xr.model.WatchlistItem
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.aenua.lightsout.xr.state.WorkbenchUiState
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.components.*
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Immutable
private data class RightNewsUiSlice(
    val watchlist: List<WatchlistItem>,
    val focusSymbol: String,
    val allDisplayed: List<String>,
    val loadingNews: Boolean,
    val newsTabIndex: Int,
    val newsFeed: NewsFeedState,
    val previewArticle: NewsArticleItem?,
)

private fun buildRightNewsSlice(st: WorkbenchUiState): RightNewsUiSlice = RightNewsUiSlice(
    watchlist = st.watchlist,
    focusSymbol = st.focusSymbol,
    allDisplayed = st.allDisplayedSymbols(),
    loadingNews = st.loadingNews,
    newsTabIndex = st.newsTabIndex,
    newsFeed = st.newsFeed,
    previewArticle = st.previewArticle,
)

/**
 * Right Planar WindowContainer (`RightNewsWindow`):
 * Ported 1:1 from `.drawer` + `.news-card` in `src/app/static/styles.css`:
 * - `#242426` Apple Stocks charcoal rail
 * - `#1D1D1F` `CapsuleSegGroup` category switcher (`公告 / 资讯 / 电报`)
 * - `#2C2C2F` news cards with `1.dp` subtle hairline, crisp `14.sp` 2-line headlines & muted snippets
 * - Built-in `#1C1C1E` editorial reader overlay so users never leave `StageStyle.Mixed`
 */
@Composable
fun RightNewsScreen() {
    val sliceFlow = remember {
        WorkbenchStore.state
            .map { buildRightNewsSlice(it) }
            .distinctUntilChanged()
    }
    val state by sliceFlow.collectAsState(initial = buildRightNewsSlice(WorkbenchStore.state.value))
    val focusItem = remember(state.watchlist, state.focusSymbol) {
        state.watchlist.firstOrNull { it.symbol == state.focusSymbol }
    }

    AppleDarkWindowShell(backgroundColor = AppColors.bgRail) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Drawer Header (auto-switches to multi-stock news whenever multiple stocks are displayed across open screens)
            val allDisplayed = state.allDisplayed
            val isMultiMode = allDisplayed.size > 1
            val selectedNamesSubtitle = remember(allDisplayed, state.watchlist, state.focusSymbol) {
                if (allDisplayed.size > 1) {
                    val bySym = state.watchlist.associateBy { it.symbol }
                    val ordered = if (state.focusSymbol in allDisplayed) {
                        listOf(state.focusSymbol) + allDisplayed.filterNot { it == state.focusSymbol }
                    } else allDisplayed
                    ordered.take(4).joinToString(" · ") { sym -> bySym[sym]?.name ?: sym }
                } else {
                    val singleSym = allDisplayed.firstOrNull() ?: state.focusSymbol
                    "$singleSym · 公告 · 资讯 · 7×24电报"
                }
            }
            val singleFocusItem = remember(allDisplayed, state.watchlist, state.focusSymbol) {
                val singleSym = allDisplayed.firstOrNull() ?: state.focusSymbol
                state.watchlist.firstOrNull { it.symbol == singleSym } ?: focusItem
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = if (isMultiMode) {
                            "多股资讯 (${allDisplayed.size})"
                        } else {
                            "${singleFocusItem?.name ?: state.focusSymbol} 资讯"
                        },
                        style = PicoTheme.typography.titleLarge.copy(
                            fontSize = 17.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = AppColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = selectedNamesSubtitle,
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconSquareBtn(
                    glyph = if (state.loadingNews) "…" else "↻",
                    size = 28.dp,
                    onClick = { WorkbenchStore.refreshNewsFeed() },
                )
            }

            // Capsule Category Switcher (.seg-group)
            val tabs = listOf(
                "公告 (${state.newsFeed.announcements.size})",
                "资讯 (${state.newsFeed.stockNews.size})",
                "电报 (${state.newsFeed.telegraphs.size})",
            )
            CapsuleSegGroup(
                options = tabs,
                selectedIndex = state.newsTabIndex,
                onSelect = { WorkbenchStore.setNewsTab(it) },
                equalWidth = true,
            )

            val activeList = when (state.newsTabIndex) {
                0 -> state.newsFeed.announcements
                1 -> state.newsFeed.stockNews
                else -> state.newsFeed.telegraphs
            }

            if (activeList.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (state.loadingNews) "正在同步一手公告与资讯..." else "暂无近期资讯条目",
                        style = PicoTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                        color = AppColors.textMuted,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(activeList) { _, article ->
                        NewsCardRow(
                            article = article,
                            onClick = { WorkbenchStore.openArticlePreview(article) },
                        )
                    }
                }
            }
        }

        state.previewArticle?.let { art ->
            ArticleInAppReaderOverlay(
                article = art,
                onClose = { WorkbenchStore.openArticlePreview(null) },
            )
        }
    }
}

@Composable
private fun NewsCardRow(
    article: NewsArticleItem,
    onClick: () -> Unit,
) {
    val cardShape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(AppColors.bgNewsCard)
            .border(1.dp, AppColors.borderSubtle, cardShape)
            .subtleSpatialHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // .news-meta
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (article.stockName.isNotBlank()) {
                    val tagShape = RoundedCornerShape(4.dp)
                    Box(
                        modifier = Modifier
                            .clip(tagShape)
                            .background(AppColors.bgCardActive)
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    ) {
                        Text(
                            text = article.stockName,
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = AppColors.textPrimary,
                            maxLines = 1,
                        )
                    }
                }
                val metaLabel = article.category.ifBlank { article.source }
                if (metaLabel.isNotBlank()) {
                    Text(
                        text = metaLabel,
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                        color = AppColors.textSecondary,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = article.date,
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                ),
                color = AppColors.textMuted,
                maxLines = 1,
            )
        }

        // .news-title
        Text(
            text = article.title,
            style = PicoTheme.typography.titleSmall.copy(
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = AppColors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        // .news-snippet
        if (article.snippet.isNotBlank() && article.snippet != article.title) {
            Text(
                text = article.snippet,
                style = PicoTheme.typography.bodySmall.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                ),
                color = AppColors.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ArticleInAppReaderOverlay(
    article: NewsArticleItem,
    onClose: () -> Unit,
) {
    var loadWebPage by remember(article.url) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bgModalBackdrop)
            .padding(14.dp),
    ) {
        val sheetShape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(sheetShape)
                .background(AppColors.bgCanvas)
                .border(1.dp, AppColors.borderStrong, sheetShape)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${article.source.ifBlank { "一手资讯" }} · ${article.date}",
                    style = PicoTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = AppColors.textSecondary,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (article.url.startsWith("http")) {
                        SleekPillButton(
                            label = if (loadWebPage) "纯享摘要" else "网页原文",
                            small = true,
                            variant = if (loadWebPage) PillVariant.BlueSoft else PillVariant.Dark,
                            onClick = { loadWebPage = !loadWebPage },
                        )
                    }
                    IconSquareBtn(glyph = "✕", onClick = onClose, size = 28.dp)
                }
            }

            EditorialHairline()

            Text(
                text = article.title,
                style = PicoTheme.typography.titleLarge.copy(
                    fontSize = 19.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = AppColors.textPrimary,
            )

            if (loadWebPage && article.url.startsWith("http")) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = WebViewClient()
                            loadUrl(article.url)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp)),
                )
            } else {
                Text(
                    text = article.snippet.ifBlank { article.title },
                    style = PicoTheme.typography.bodyLargeMultiline.copy(
                        fontSize = 14.5.sp,
                        lineHeight = 23.sp,
                    ),
                    color = AppColors.textEditorialBody,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}
