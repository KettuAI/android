package sh.kettu.android.ui.marketplace

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.AppRoute
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.app.YouSubPage
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.LocalLanguageVersion
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AccountAvatar
import sh.kettu.kit.client.addCommunityWorkflow
import sh.kettu.kit.client.addSkill
import sh.kettu.kit.client.communityInstalled
import sh.kettu.kit.client.marketCommunity
import sh.kettu.kit.client.marketPublished
import sh.kettu.kit.client.marketplace
import sh.kettu.kit.client.plugins
import sh.kettu.kit.client.workflows
import sh.kettu.kit.model.CommunityInstalled
import sh.kettu.kit.model.CommunityItem
import sh.kettu.kit.model.InstalledKettuPlugin
import sh.kettu.kit.model.MarketPublished
import sh.kettu.kit.model.MarketSettings
import sh.kettu.kit.model.MineListing
import sh.kettu.kit.model.SkillSource
import sh.kettu.kit.model.WorkflowEntry

/**
 * Publisher's own Marketplace page reached from the top-right avatar button (D1).
 * Keeps all publishing and listing management flows reachable; expanded into the full creator
 * profile, 30-day chart, and 3-step publish sheet in the follow-up pull request.
 */
@Composable
fun MarketYouScreen(
    app: AppModel,
    host: HostModel,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val _lang = LocalLanguageVersion.current
    val hostUi by host.state.collectAsState()
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var published by remember(host.id) { mutableStateOf<MarketPublished?>(null) }
    var mineListingTarget by remember { mutableStateOf<MineListing?>(null) }
    var publishFolderReq by remember { mutableStateOf<Pair<String?, String?>?>(null) }

    suspend fun reload() {
        published = runCatching { host.client.marketPublished() }.getOrNull()
    }

    LaunchedEffect(host.id) { reload() }

    val handle = published?.mine?.publisher?.handle

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.desk)
            .navigationBarsPadding(),
    ) {
        MarketTopBar(
            title = handle?.let { "@$it" } ?: KettuStrings.t("Your page"),
            subtitle = hostUi.name,
            onBack = onBack,
            trailing = if (!handle.isNullOrBlank()) {
                {
                    MarketIconButton(
                        icon = KettuIcon.Share,
                        onClick = {
                            clipboard.setText(AnnotatedString("https://marketplace.kettu.sh/@$handle"))
                            app.showToast(KettuStrings.t("Link copied"))
                        },
                    )
                }
            } else {
                null
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "you_published_content") {
                PublishedTabContent(
                    app = app,
                    host = host,
                    published = published,
                    onReload = { scope.launch { reload() } },
                    onSelectListing = { mineListingTarget = it },
                    onOpenPublishFolder = { path, draftId -> publishFolderReq = path to draftId },
                    onOpenAccountSettings = { onNavigate(AppRoute.YouPage(YouSubPage.Account)) },
                )
            }
        }
    }

    mineListingTarget?.let { listing ->
        MineListingManageSheet(
            app = app,
            host = host,
            listing = listing,
            onDismiss = { mineListingTarget = null },
            onChanged = {
                mineListingTarget = null
                scope.launch { reload() }
            },
        )
    }

    publishFolderReq?.let { (initialPath, draftId) ->
        PublishFolderSheet(
            app = app,
            host = host,
            account = published?.account,
            existingHandle = handle,
            initialPath = initialPath,
            draftId = draftId,
            onDismiss = { publishFolderReq = null },
            onPublished = {
                publishFolderReq = null
                scope.launch { reload() }
            },
        )
    }
}

/** Public publisher profile page (single-column phone layout for @handle listings). */
@Composable
fun MarketPublisherScreen(
    app: AppModel,
    host: HostModel,
    handle: String,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val _lang = LocalLanguageVersion.current
    val colors = Palette.colors
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val locale = if (KettuStrings.isChinese()) "zh-CN" else "en"

    var items by remember(host.id, handle) { mutableStateOf<List<CommunityItem>>(emptyList()) }
    var settings by remember(host.id) { mutableStateOf(MarketSettings()) }
    var installedPlugins by remember(host.id) { mutableStateOf<List<InstalledKettuPlugin>>(emptyList()) }
    var workflows by remember(host.id) { mutableStateOf<List<WorkflowEntry>>(emptyList()) }
    var communityInstalledState by remember(host.id) { mutableStateOf<CommunityInstalled?>(null) }
    var selectedKind by remember(handle) { mutableStateOf(DiscoverKindFilter.All) }
    var installingKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loading by remember(host.id, handle) { mutableStateOf(true) }
    var error by remember(host.id, handle) { mutableStateOf<String?>(null) }

    suspend fun reload() {
        loading = true
        error = null
        runCatching {
            settings = runCatching { host.client.marketplace() }.getOrDefault(settings)
            installedPlugins = runCatching { host.client.plugins() }.getOrDefault(emptyList())
            workflows = runCatching { host.client.workflows() }.getOrDefault(emptyList())
            communityInstalledState = runCatching { host.client.communityInstalled() }.getOrNull()
            val dir = host.client.marketCommunity(publisher = handle)
            items = dir.items
            dir.items.forEach { MarketRouteCache.putCommunity(host.id, it) }
        }.onFailure { error = it.message ?: KettuStrings.t("Could not load publisher") }
        loading = false
    }

    LaunchedEffect(host.id, handle) { reload() }

    val entries = remember(items, locale, settings, installedPlugins, workflows, communityInstalledState) {
        items.map { it.toDiscoverEntry(locale, settings, installedPlugins, workflows, communityInstalledState) }
    }
    val isOfficial = remember(items) { items.any { it.official == true } }
    val displayName = if (isOfficial && handle == "kettu-labs") "Kettu" else "@$handle"
    val totalInstalls = remember(items) { items.sumOf { it.installs ?: 0 } }
    val visibleEntries = remember(entries, selectedKind) {
        if (selectedKind == DiscoverKindFilter.All) entries else entries.filter { it.filterKind == selectedKind }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.desk)
            .navigationBarsPadding(),
    ) {
        MarketTopBar(
            title = "",
            onBack = onBack,
            showDivider = false,
            trailing = {
                MarketIconButton(
                    icon = KettuIcon.Share,
                    onClick = {
                        clipboard.setText(AnnotatedString("https://marketplace.kettu.sh/@$handle"))
                        app.showToast(KettuStrings.t("Link copied"))
                    },
                )
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!error.isNullOrBlank()) {
                item(key = "pub_error") { MarketBanner(text = error!!, tone = "danger") }
            }

            // Profile header
            item(key = "pub_header") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isOfficial && handle == "kettu-labs") {
                        MarketKettuTile(size = 72.dp)
                    } else {
                        AccountAvatar(name = handle, avatarUrl = null, size = 72.dp)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = displayName,
                            style = KettuType.pageTitle.copy(fontSize = 24.sp, fontWeight = FontWeight.Medium),
                            color = colors.ink,
                        )
                        if (isOfficial) MarketOfficialBadge(size = 18.dp)
                    }
                    Text(
                        text = "@$handle",
                        style = KettuType.facts.copy(fontSize = 14.sp),
                        color = colors.ink2,
                    )
                }
            }

            // Stats card
            item(key = "pub_stats") {
                MarketGroupedCard(padding = PaddingValues(vertical = 14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = entries.size.toString(),
                                style = KettuType.navTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium),
                                color = colors.ink,
                            )
                            Text(text = KettuStrings.t("Listings"), style = KettuType.facts.copy(fontSize = 12.sp), color = colors.ink2)
                        }
                        Box(modifier = Modifier.width(0.5.dp).height(34.dp).background(colors.lineSubtle))
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = formatCompactInstalls(totalInstalls),
                                style = KettuType.navTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium),
                                color = colors.ink,
                            )
                            Text(text = KettuStrings.t("Installs"), style = KettuType.facts.copy(fontSize = 12.sp), color = colors.ink2)
                        }
                    }
                }
            }

            // Kind filter chips (only kinds present on this publisher's listings)
            val availableKinds = listOf(
                DiscoverKindFilter.Plugins to KettuStrings.t("Plugins"),
                DiscoverKindFilter.Skills to KettuStrings.t("Skills"),
                DiscoverKindFilter.Mcp to KettuStrings.t("MCP servers"),
                DiscoverKindFilter.Workflows to KettuStrings.t("Workflows"),
            ).filter { (k, _) -> entries.any { it.filterKind == k } }

            if (availableKinds.size > 1) {
                item(key = "pub_chips") {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MarketFilterChip(
                            label = KettuStrings.t("All"),
                            selected = selectedKind == DiscoverKindFilter.All,
                            count = entries.size,
                            onClick = { selectedKind = DiscoverKindFilter.All },
                        )
                        availableKinds.forEach { (k, label) ->
                            val cnt = entries.count { it.filterKind == k }
                            MarketFilterChip(
                                label = label,
                                selected = selectedKind == k,
                                count = cnt,
                                onClick = { selectedKind = k },
                            )
                        }
                    }
                }
            }

            if (loading && entries.isEmpty()) {
                item(key = "pub_loading") { MarketLoadingCard(KettuStrings.t("Loading listings…")) }
            } else if (visibleEntries.isEmpty()) {
                item(key = "pub_empty") {
                    MarketGroupedCard(padding = PaddingValues(16.dp)) {
                        Text(
                            text = KettuStrings.t("No public listings yet."),
                            style = KettuType.facts,
                            color = colors.ink2,
                        )
                    }
                }
            } else {
                item(key = "pub_list") {
                    MarketGroupedCard {
                        visibleEntries.forEachIndexed { idx, entry ->
                            if (idx > 0) MarketCardDivider(startIndent = 74.dp)
                            MarketDiscoverRow(
                                entry = entry,
                                omitKindInMeta = selectedKind != DiscoverKindFilter.All,
                                installing = entry.key in installingKeys,
                                onOpen = {
                                    onNavigate(AppRoute.MarketItem(host.id, entry.itemKind, entry.itemId))
                                },
                                onInstallClick = {
                                    when (entry.filterKind) {
                                        DiscoverKindFilter.Skills -> {
                                            installingKeys = installingKeys + entry.key
                                            scope.launch {
                                                runCatching {
                                                    host.client.addSkill(SkillSource.Kettu(entry.itemId))
                                                    app.showToast(KettuStrings.tf("%@ installed", entry.title))
                                                    reload()
                                                }.onFailure { error = it.message }
                                                installingKeys = installingKeys - entry.key
                                            }
                                        }
                                        DiscoverKindFilter.Workflows -> {
                                            installingKeys = installingKeys + entry.key
                                            scope.launch {
                                                runCatching {
                                                    host.client.addCommunityWorkflow(entry.itemId, approve = true)
                                                    app.showToast(KettuStrings.tf("%@ installed", entry.title))
                                                    reload()
                                                }.onFailure { error = it.message }
                                                installingKeys = installingKeys - entry.key
                                            }
                                        }
                                        else -> onNavigate(AppRoute.MarketItem(host.id, entry.itemKind, entry.itemId))
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
