@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.darlex.workspace.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.GlobalNewsCatalog
import app.darlex.workspace.NewsArticle
import app.darlex.workspace.NewsCategories
import app.darlex.workspace.NewsRepository
import app.darlex.workspace.NewsRequest
import app.darlex.workspace.SolarTabs
import app.darlex.workspace.SourcesExtractor
import app.darlex.workspace.TaskSoundController
import app.darlex.workspace.TaskSoundEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Solar 3.4.1 — Tab 2, the worldwide News reader.
 *
 * Powered by [GlobalNewsCatalog] + [NewsRepository]: global aggregators (Google News RSS across
 * 79 regional editions, Bing News, Yahoo News, GDELT DOC 2.0, Hacker News, Spaceflight News) and
 * 500+ live-verified direct publisher feeds across 300+ publishers in 70+ countries.
 *
 * Solar 3.4.4 — clean header: worldwide search bar, eight category chips (Top, World, Tech,
 * Business, Science, Sports, Health, Culture) and a Load more footer. The Region & edition and
 * World sources pills and their sheets are gone; every refresh, category switch, Load more and
 * worldwide search always requests the default Global view across ALL world sources
 * (`region = "Global"`, no country edition, no publisher filter) and the repository round-robin
 * interleaves the six world regions so each batch is a balanced global mix. Editorial cards show
 * the real favicon, relative time (ASCII 0-9), headline and a 1–2 line summary; tapping a card
 * opens the article in Solar's Internal In-App Browser and the compact "Ask Solar" pill opens a
 * fresh chat. Results are cached per category/search key in `cacheDir` (`solar_news_v2_<key>.json`).
 */
@Composable
fun NewsScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tabInset = LocalTabBarInset.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var category by rememberSaveable { mutableStateOf(NewsCategories.TOP) }
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var articles by remember { mutableStateOf<List<NewsArticle>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var offline by remember { mutableStateOf(false) }
    var loadedOnce by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(1) }
    var visibleCount by remember { mutableStateOf(NewsRepository.PAGE_SIZE) }
    var loadSeq by remember { mutableStateOf(0) }

    fun clearSearch() { query = ""; submitted = "" }

    fun load(reset: Boolean) {
        val seq = ++loadSeq
        // Solar 3.4.4 — always the default Global request: region Global, no edition, no publisher,
        // so every refresh, category switch, Load more and worldwide search spans ALL world sources.
        val req = NewsRequest(
            category = category,
            query = submitted,
            page = if (reset) 1 else page + 1
        )
        val key = NewsRepository.cacheKeyFor(req)
        if (reset) {
            loading = true
            offline = false
            visibleCount = NewsRepository.PAGE_SIZE
            page = 1
        } else {
            loadingMore = true
        }
        scope.launch {
            if (reset) {
                // Serve this exact category/search view from the cache at once.
                val cached = withContext(Dispatchers.IO) {
                    try { NewsRepository.loadResult(ctx.cacheDir, key) } catch (_: Exception) { null }
                }
                if (cached != null && cached.articles.isNotEmpty() && seq == loadSeq) {
                    articles = cached.articles
                } else if (seq == loadSeq && req.category == NewsCategories.TOP && !req.isSearch && articles.isEmpty()) {
                    // First launch after the 3.4.0 upgrade: show the legacy cache instantly.
                    val legacy = withContext(Dispatchers.IO) { try { NewsRepository.readCache(ctx.filesDir) } catch (_: Exception) { emptyList() } }
                    if (legacy.isNotEmpty() && seq == loadSeq) articles = legacy
                }
            }
            val fresh = withContext(Dispatchers.IO) {
                try {
                    if (req.isSearch) NewsRepository.searchNews(req.query, req.region, req.edition, req.publisher, req.page)
                    else NewsRepository.fetchNews(req)
                } catch (_: Exception) { null }
            }
            if (seq != loadSeq) return@launch
            if (fresh != null && fresh.articles.isNotEmpty()) {
                val merged = if (reset) fresh.articles
                else NewsRepository.dedupeAndRank(articles + fresh.articles, System.currentTimeMillis(), NewsRepository.POOL_MAX, NewsRepository.MAX_PER_SOURCE)
                articles = merged
                if (!reset) page = req.page
                offline = false
                loadedOnce = true
                withContext(Dispatchers.IO) {
                    try {
                        NewsRepository.saveResult(ctx.cacheDir, key, fresh.copy(articles = merged))
                        if (reset && req.category == NewsCategories.TOP && !req.isSearch) {
                            NewsRepository.writeCache(ctx.filesDir, merged, System.currentTimeMillis())
                        }
                    } catch (_: Exception) {}
                }
            } else {
                if (articles.isEmpty()) {
                    articles = withContext(Dispatchers.IO) { try { NewsRepository.readCache(ctx.filesDir) } catch (_: Exception) { emptyList() } }
                }
                if (reset) offline = true
            }
            loading = false
            loadingMore = false
            loadedOnce = true
        }
    }

    fun submitSearch() {
        val q = GlobalNewsCatalog.sanitizeQuery(query)
        query = q
        if (q.isBlank()) { submitted = ""; return }
        if (q == submitted) load(true) else submitted = q
    }

    LaunchedEffect(category, submitted) {
        // Any change of category or worldwide search loads the default all-world-sources view.
        load(true)
    }

    val poolSize: Int = remember(articles, category, query, submitted) {
        val base = if (submitted.isNotBlank()) articles else NewsRepository.filterByCategory(articles, category)
        val filtered = if (query.isBlank() || query == submitted) base else NewsRepository.search(base, query)
        filtered.size
    }
    val shown: List<NewsArticle> = remember(articles, category, query, submitted, visibleCount) {
        val base = if (submitted.isNotBlank()) articles else NewsRepository.filterByCategory(articles, category)
        val filtered = if (query.isBlank() || query == submitted) base else NewsRepository.search(base, query)
        filtered.take(visibleCount)
    }
    val now = System.currentTimeMillis()

    // v3.3.3 — the story list fills the whole canvas and scrolls underneath a floating foggy
    // header (solid pal.bg behind the title row, search bar and category chips + 28 dp top-down
    // fog fade); the empty-state Solar pose stays completely fixed. v3.4.4 — the Region & edition
    // and World sources pills row is gone: zero blank gap between the search bar and the chips.
    FoggyHeaderPage(
        modifier = Modifier.fillMaxSize(),
        initialHeaderHeight = statusTop + 176.dp,
        header = {
            Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                // ---- Header: "News" + live refresh button ----
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("News", color = Color(pal.text), fontSize = fsp(25f), fontWeight = FontWeight.Bold)
                        Text(
                            when {
                                loading -> "Fetching fresh stories…"
                                submitted.isNotBlank() -> "Worldwide search · ${GlobalNewsCatalog.summary()}"
                                else -> "Daily stories from worldwide sources"
                            },
                            color = Color(pal.textMuted), fontSize = fsp(12.2f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    val refreshInteraction = remember { MutableInteractionSource() }
                    // v3.3.0 — the refresh icon spins smoothly while fresh stories are loading.
                    val refreshSpin = if (loading) {
                        val spin = rememberInfiniteTransition(label = "newsRefreshSpin")
                        val angle by spin.animateFloat(
                            initialValue = 0f,
                            targetValue = 360f,
                            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
                            label = "newsRefreshAngle"
                        )
                        angle
                    } else 0f
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .pressScale(0.90f)
                            .clip(CircleShape)
                            .background(Color(pal.bgTertiary))
                            .clickable(interactionSource = refreshInteraction, indication = null, onClickLabel = "Refresh news") {
                                TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                load(true)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        SolarIcon(
                            DarlexIcons.Refresh,
                            "Refresh news",
                            Modifier.size(20.dp).graphicsLayer { rotationZ = refreshSpin },
                            tint = Color(pal.text)
                        )
                    }
                }

                // ---- Worldwide search bar (optional, never auto-focuses) ----
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(pal.bgTertiary))
                        .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SolarIcon(DarlexIcons.Search, null, Modifier.size(17.dp), tint = Color(pal.textMuted))
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            if (query.isEmpty()) {
                                Text("Search worldwide news, topics or publishers", color = Color(pal.textMuted).copy(alpha = 0.8f), fontSize = fsp(14f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(14f)),
                                cursorBrush = SolidColor(Color(pal.accent)),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { TaskSoundController.play(ctx, TaskSoundEvent.TAP); submitSearch() }),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (query.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .pressScale(0.85f)
                                    .clip(CircleShape)
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Clear search") {
                                        query = ""
                                        if (submitted.isNotBlank()) submitted = ""
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                SolarIcon(DarlexIcons.Close, "Clear search", Modifier.size(14.dp), tint = Color(pal.textMuted))
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .pressScale(0.88f)
                                .clip(CircleShape)
                                .background(if (query.isNotBlank()) Color(pal.accentSoft) else Color(pal.bgTertiary))
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Search worldwide") {
                                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                    submitSearch()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            SolarIcon(DarlexIcons.Search, "Search worldwide news", Modifier.size(16.dp), tint = if (query.isNotBlank()) Color(pal.accent) else Color(pal.textMuted))
                        }
                    }
                }

                // ---- Category chips: Top · World · Tech · Business · Science · Sports · Health · Culture ----
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (cat in NewsCategories.ALL) {
                        val active = cat.id == category
                        val interaction = remember(cat.id) { MutableInteractionSource() }
                        // v3.3.0 — smooth animated chip colour + scale transition between active / inactive.
                        val chipBg by animateColorAsState(
                            targetValue = if (active) Color(pal.text) else Color(pal.bgTertiary),
                            animationSpec = tween(SolarMotion.FADE_MS),
                            label = "newsChipBg"
                        )
                        val chipText by animateColorAsState(
                            targetValue = if (active) Color(pal.bg) else Color(pal.textMuted),
                            animationSpec = tween(SolarMotion.FADE_MS),
                            label = "newsChipText"
                        )
                        val chipScale by animateFloatAsState(
                            targetValue = if (active) 1.05f else 1f,
                            animationSpec = SolarMotion.SnappySpring,
                            label = "newsChipScale"
                        )
                        Box(
                            modifier = Modifier
                                .graphicsLayer {
                                    scaleX = chipScale
                                    scaleY = chipScale
                                }
                                .pressScale(0.94f)
                                .clip(RoundedCornerShape(50))
                                .background(chipBg)
                                .clickable(interactionSource = interaction, indication = null, onClickLabel = cat.label) {
                                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                    if (category != cat.id) {
                                        category = cat.id
                                        clearSearch()
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text(
                                cat.label,
                                color = chipText,
                                fontSize = fsp(12.8f),
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    ) { topInset ->
        // ---- Stories ----
        if (loading) {
            // v3.3.1 — a full stack of 5 shimmer skeleton cards while fetching, replacing any
            // cached stories so the screen shows one unified loading state instead of a single
            // skeleton card above real stories. Scrollable so nothing gets clipped.
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = topInset + 4.dp, bottom = navBottom + tabInset + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(5) { i ->
                    NewsSkeletonCard(modifier = Modifier.staggeredAppear(i))
                }
            }
        } else if (shown.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(top = topInset, bottom = tabInset + navBottom)) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SolarPoseImage(
                        pose = if (loading) SolarPose.THINK else SolarPose.SLEEP,
                        size = 124.dp,
                        contentDescription = if (loading) "Solar thinking" else "Solar resting"
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        when {
                            loading -> "Loading today's stories…"
                            offline -> "No connection right now"
                            submitted.isNotBlank() -> "No worldwide stories match \"$submitted\""
                            query.isNotBlank() -> "No stories match \"$query\""
                            else -> "No stories yet"
                        },
                        color = Color(pal.text),
                        fontSize = fsp(17f),
                        fontWeight = FontWeight.SemiBold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (offline) "Solar will show the cached stories as soon as you're back online."
                        else "Tap Refresh to pull the latest worldwide stories.",
                        color = Color(pal.textMuted),
                        fontSize = fsp(12.8f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    if (!loading) {
                        Spacer(Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .pressScale(0.94f)
                                .clip(RoundedCornerShape(50))
                                .background(Color(pal.accent))
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                    load(true)
                                }
                                .padding(horizontal = 18.dp, vertical = 9.dp)
                        ) {
                            Text("Refresh", color = Color(pal.onAccent), fontSize = fsp(13f), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = topInset + 4.dp, bottom = navBottom + tabInset + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (offline) {
                    item {
                        Text(
                            "Offline · showing saved stories",
                            color = Color(pal.textMuted),
                            fontSize = fsp(11.5f),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
                itemsIndexed(shown, key = { _, article -> article.id + "|" + article.url }) { index, article ->
                    NewsCard(
                        article = article,
                        now = now,
                        modifier = Modifier.staggeredAppear(index),
                        onOpen = {
                            TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                            vm.openInAppBrowser(article.url)
                        },
                        onAsk = {
                            TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                            vm.startPromptInChat(NewsRepository.askPrompt(article))
                        }
                    )
                }
                item {
                    // ---- Load more / deeper fetch footer ----
                    Box(modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                        val moreInPool = visibleCount < poolSize
                        val label = when {
                            loadingMore -> "Fetching more stories…"
                            moreInPool -> "Load more"
                            page < 8 -> "Fetch deeper stories"
                            else -> "Refresh for the latest"
                        }
                        Box(
                            modifier = Modifier
                                .pressScale(0.94f)
                                .clip(RoundedCornerShape(50))
                                .background(Color(pal.bgTertiary))
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = label) {
                                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                    when {
                                        loadingMore -> {}
                                        moreInPool -> visibleCount += NewsRepository.PAGE_SIZE
                                        page < 8 -> { load(false); visibleCount += NewsRepository.PAGE_SIZE }
                                        else -> load(true)
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 10.dp)
                        ) {
                            Text(label, color = Color(pal.text), fontSize = fsp(12.8f), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

}

/** Host used for the source favicon: the catalog domain, the article host, or a known source map. */
private fun NewsArticle.domainHost(): String {
    val d = domain.trim()
    if (d.isNotBlank()) return d
    val byName = GlobalNewsCatalog.domainForPublisher(source)
    if (byName.isNotBlank()) return byName
    val h = SourcesExtractor.domainOf(url)
    if (h.isNotBlank() && !h.endsWith("google.com", ignoreCase = true) && !h.endsWith("bing.com", ignoreCase = true)) return h
    val s = source.trim().lowercase()
    val known = when {
        s.contains("bbc") -> "bbc.com"
        s.contains("npr") -> "npr.org"
        s.contains("techcrunch") -> "techcrunch.com"
        s.contains("verge") -> "theverge.com"
        s.contains("ars") -> "arstechnica.com"
        s.contains("hacker") -> "ycombinator.com"
        s.contains("yahoo") -> "yahoo.com"
        s.contains("reuters") -> "reuters.com"
        s.contains("guardian") -> "theguardian.com"
        s.contains("nytimes") || s.contains("new york times") -> "nytimes.com"
        else -> ""
    }
    return known.ifEmpty { h }
}

@Composable
private fun NewsCard(
    article: NewsArticle,
    now: Long,
    onOpen: () -> Unit,
    onAsk: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    val cardInteraction = remember(article.url) { MutableInteractionSource() }
    val askInteraction = remember(article.url) { MutableInteractionSource() }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(0.985f)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(pal.bgElevated))
            .clickable(interactionSource = cardInteraction, indication = null, onClickLabel = "Open article") { onOpen() }
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // v3.2.1 — source badge now leads with the real site favicon.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(pal.accentSoft))
                    .padding(start = 4.dp, end = 8.dp, top = 3.dp, bottom = 3.dp)
            ) {
                SourceFaviconBadge(
                    domain = article.domainHost(),
                    size = 15.dp,
                    shape = CircleShape
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    article.source.ifBlank { "News" },
                    color = Color(pal.accent),
                    fontSize = fsp(10.5f),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val rel = NewsRepository.relativeTime(article.publishedAt, now)
            if (rel.isNotBlank()) {
                Spacer(Modifier.width(7.dp))
                Text(rel, color = Color(pal.textMuted), fontSize = fsp(11f), maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            // v3.2.1 — real article thumbnail when the RSS carries a safe https image,
            // otherwise the site's real favicon badge.
            ArticleThumbnail(
                imageUrl = article.imageUrl,
                domain = article.domainHost(),
                size = 46.dp
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            article.title,
            color = Color(pal.text),
            fontSize = fsp(15.6f),
            lineHeight = fsp(20.5f),
            fontWeight = FontWeight.Bold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        if (article.snippet.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                article.snippet,
                color = Color(pal.textMuted),
                fontSize = fsp(12.8f),
                lineHeight = fsp(17.5f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Compact "Ask Solar" pill — opens a fresh chat asking Solar to summarize the story.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .pressScale(0.94f)
                    .clip(RoundedCornerShape(50))
                    .background(Color(pal.accentSoft))
                    .clickable(interactionSource = askInteraction, indication = null, onClickLabel = "Ask Solar about this story") { onAsk() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                SolarIcon(DarlexIcons.ChatPlus, null, Modifier.size(14.dp), tint = Color(pal.accent))
                Spacer(Modifier.width(5.dp))
                Text("Ask Solar", color = Color(pal.accent), fontSize = fsp(11.8f), fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.weight(1f))
            SolarIcon(DarlexIcons.Globe, null, Modifier.size(14.dp), tint = Color(pal.textMuted))
            Spacer(Modifier.width(5.dp))
            Text("Read in Solar", color = Color(pal.textMuted), fontSize = fsp(11.5f))
        }
    }
}

/**
 * Solar 3.3.0 — Daily News loading skeleton: soft rounded blocks filled with [shimmerBrush] so a
 * horizontal light band sweeps smoothly across each card while fresh stories load.
 * Solar 3.3.1 — shown as a stack of 5 cards matching the real card geometry and 10 dp spacing.
 */
@Composable
private fun NewsSkeletonCard(modifier: Modifier = Modifier) {
    val pal = LocalPal.current
    val base = if (pal.isLight) Color(0xFFEDEDF0) else Color(pal.bgTertiary)
    val highlight = if (pal.isLight) Color(0xFFF8F8FA) else Color(pal.bgElevated)
    val brush = shimmerBrush(base = base, highlight = highlight)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Color(pal.bgElevated))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(92.dp).height(18.dp).clip(RoundedCornerShape(50)).background(brush))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.width(44.dp).height(11.dp).clip(RoundedCornerShape(50)).background(brush))
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(brush))
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(17.dp).clip(RoundedCornerShape(6.dp)).background(brush))
        Spacer(Modifier.height(7.dp))
        Box(Modifier.fillMaxWidth(0.82f).height(17.dp).clip(RoundedCornerShape(6.dp)).background(brush))
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth(0.64f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(brush))
    }
}
