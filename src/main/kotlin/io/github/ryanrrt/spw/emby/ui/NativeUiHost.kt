@file:OptIn(
    com.xuncorp.spw.workshop.api.UnstableSpwWorkshopApi::class,
    androidx.compose.runtime.InternalComposeApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package io.github.ryanrrt.spw.emby.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xuncorp.spw.workshop.api.WorkshopApi
import com.xuncorp.spw.workshop.api.hook.ComposableHook
import com.xuncorp.spw.workshop.api.hook.HookHandle
import com.xuncorp.spw.workshop.api.hook.UiHookCall
import io.github.ryanrrt.spw.emby.AppSession
import io.github.ryanrrt.spw.emby.EmbyPlugin
import io.github.ryanrrt.spw.emby.credentials.CredentialStore
import io.github.ryanrrt.spw.emby.i18n.AppLang
import io.github.ryanrrt.spw.emby.i18n.HostLocale
import io.github.ryanrrt.spw.emby.i18n.I18n
import io.github.ryanrrt.spw.emby.model.EmbyModels
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val LocalStrings = staticCompositionLocalOf<I18n.Strings> { I18n.of(AppLang.ZH_CN) }

/** 仅追加本插件页面；在共享配置页之后绘制，避免争用替换槽位。 */
object NativeUiHost {
    private var handle: HookHandle? = null
    private var state: NativeState? = null
    private var sidebar: NativeSidebar? = null
    private var configBinding: HostUiResolver.ConfigPage? = null
    var sidebarUnavailable by mutableStateOf(false)
        private set

    @JvmStatic
    fun install(version: String, session: AppSession, store: CredentialStore) {
        HostTheme.validate()
        val loader = NativeUiHost::class.java.classLoader
        val reflection = HostUiResolver.reflection(loader)
        val binding = HostUiResolver.configPage(reflection)
        configBinding = binding
        try {
            val target = binding.target
            handle =
                WorkshopApi.hookRegistrar.afterComposable(
                    target.declaringClass.name,
                    target.name,
                    binding.caller.name,
                    target.parameterTypes.takeWhile { it != Composer::class.java }.map { it.name },
                    100,
                    Panel,
                )
            state = NativeState(session, store)
        } catch (t: Throwable) {
            uninstall()
            throw t
        }
        sidebarUnavailable = false
        try {
            sidebar =
                NativeSidebar(HostUiResolver.sidebar(reflection, EmbyPlugin.ID)) {
                        sidebarUnavailable = true
                    }
                    .also { it.install() }
        } catch (t: Throwable) {
            sidebar?.close()
            sidebar = null
            sidebarUnavailable = true
            System.err.println(
                "[SPW Emby] Sidebar hook unavailable: " + t.javaClass.simpleName,
            )
        }
        System.out.println("[SPW Emby] Native UI resolved for host " + version)
    }

    @JvmStatic
    fun uninstall() {
        try {
            sidebar?.close()
        } finally {
            sidebar = null
            try {
                handle?.unhook()
            } finally {
                handle = null
                configBinding = null
                state?.close()
                state = null
            }
        }
    }

    private object Panel : ComposableHook() {
        @Composable
        override fun Content(call: UiHookCall) {
            val args = call.arguments
            val route = args.getOrNull(0)
            val binding = configBinding
            val id =
                try {
                    if (route != null && binding?.route?.isInstance(route) == true)
                        binding.pluginId.invoke(route)
                    else null
                } catch (t: Exception) {
                    null
                }
            val current = state
            if (id == EmbyPlugin.ID && current != null) {
                // 直接在 Composable 中读取 SPW AppConfig.languageTag（由 Compose MutableState 驱动），实现零重启即时切换语言。
                val strings = I18n.of(HostLocale.current())
                val palette = HostTheme.read()
                if (palette != null)
                    CompositionLocalProvider(
                        LocalNativePalette provides palette,
                        LocalStrings provides strings,
                    ) { Page(current) }
                else
                    Box(Modifier.fillMaxSize().background(Color(0xff20242c)).padding(24.dp)) {
                        BasicText(
                            strings.hostThemeUnavailable,
                            style = TextStyle(color = Color.White, fontSize = 16.sp),
                        )
                    }
            }
        }
    }
}

private val ink: Color
    @Composable get() = LocalNativePalette.current.text
private val muted: Color
    @Composable get() = LocalNativePalette.current.subText
private val accent: Color
    @Composable get() = LocalNativePalette.current.highlight
private val line: Color
    @Composable get() = LocalNativePalette.current.border
private val subtleLine: Color
    @Composable get() = LocalNativePalette.current.subtleBorder
private val surface: Color
    @Composable get() = LocalNativePalette.current.surface
private val background: Color
    @Composable get() = LocalNativePalette.current.background
private val rounded = RoundedCornerShape(10.dp)
private val controlShape = RoundedCornerShape(8.dp)
private val pillShape = RoundedCornerShape(50)

@Composable
private fun Modifier.card() = clip(rounded).background(surface).border(1.dp, line, rounded)

@Composable
private fun Label(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = ink,
    size: Int = 14,
    bold: Boolean = false,
    singleLine: Boolean = false,
    align: TextAlign = TextAlign.Start,
) {
    BasicText(
        text,
        modifier,
        style =
            TextStyle(
                color = color,
                fontSize = size.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = align,
            ),
        maxLines = if (singleLine) 1 else 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Badge(text: String, fg: Color, bg: Color) {
    Box(
        Modifier.clip(pillShape).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Label(text, color = fg, size = 12, bold = true, singleLine = true)
    }
}

@Composable
private fun Action(
    text: String,
    enabled: Boolean = true,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .heightIn(min = 36.dp)
            .clip(controlShape)
            .background(
                if (primary && enabled) accent
                else if (enabled) surface else LocalNativePalette.current.disabled,
            )
            .border(1.dp, if (primary && enabled) accent else line, controlShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Label(
            text,
            color =
                if (!enabled) muted
                else if (primary) LocalNativePalette.current.onHighlight else ink,
            size = 13,
            bold = primary,
            singleLine = true,
        )
    }
}

@Composable
private fun FilterChip(
    text: String,
    active: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = LocalNativePalette.current
    Box(
        Modifier.clip(pillShape)
            .background(if (active) palette.selected else palette.input)
            .border(1.dp, if (active) accent else subtleLine, pillShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Label(
            text,
            color = if (active) accent else if (enabled) ink else muted,
            size = 12,
            bold = active,
            singleLine = true,
        )
    }
}

private fun Modifier.onEnterKey(enabled: Boolean, action: (() -> Unit)?): Modifier {
    if (action == null) return this
    return onPreviewKeyEvent { event ->
        if (
            enabled &&
                event.type == KeyEventType.KeyDown &&
                (event.key == Key.Enter || event.key == Key.NumPadEnter)
        ) {
            action()
            true
        } else {
            false
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    placeholder: String = "",
    secret: Boolean = false,
    enabled: Boolean = true,
    onSubmit: (() -> Unit)? = null,
    onChange: (String) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label(label, color = muted, size = 12, singleLine = true)
        BasicTextField(
            value,
            onChange,
            Modifier.fillMaxWidth()
                .heightIn(min = 38.dp)
                .onFocusChanged { focused = it.isFocused }
                .onEnterKey(enabled, onSubmit)
                .clip(controlShape)
                .background(
                    if (enabled) LocalNativePalette.current.input
                    else LocalNativePalette.current.disabled,
                )
                .border(1.dp, if (focused && enabled) accent else line, controlShape)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(color = if (enabled) ink else muted, fontSize = 14.sp),
            visualTransformation =
                if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            cursorBrush = SolidColor(accent),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Label(placeholder, color = muted, size = 13, singleLine = true)
                    }
                    innerTextField()
                }
            },
        )
    }
}

@Composable
private fun SearchBar(s: NativeState, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    var focused by remember { mutableStateOf(false) }
    val canSearch = s.connected && !s.busy
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            s.query,
            { s.query = it },
            Modifier.weight(1f)
                .height(36.dp)
                .onFocusChanged { focused = it.isFocused }
                .onEnterKey(canSearch) { s.search() }
                .clip(controlShape)
                .background(LocalNativePalette.current.input)
                .border(1.dp, if (focused) accent else line, controlShape)
                .padding(horizontal = 12.dp),
            enabled = !s.busy,
            singleLine = true,
            textStyle = TextStyle(color = ink, fontSize = 13.sp),
            cursorBrush = SolidColor(accent),
            decorationBox = { innerTextField ->
                Row(
                    Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Label("⌕", color = if (focused) accent else muted, size = 14, singleLine = true)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (s.query.isEmpty()) {
                            Label(
                                t.searchPlaceholder,
                                color = muted,
                                size = 13,
                                singleLine = true,
                            )
                        }
                        innerTextField()
                    }
                    if (s.query.isNotEmpty()) {
                        Box(
                            Modifier.size(20.dp).clip(CircleShape).clickable(enabled = !s.busy) {
                                s.query = ""
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Label("×", color = muted, size = 14, singleLine = true)
                        }
                    }
                }
            },
        )
        Action(t.btnSearch, canSearch, primary = true) { s.search() }
    }
}

@Composable
private fun ModeTabs(s: NativeState) {
    val t = LocalStrings.current
    val enabled = s.connected && !s.busy
    Row(
        Modifier.height(36.dp)
            .clip(controlShape)
            .background(LocalNativePalette.current.input)
            .border(1.dp, line, controlShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        @Composable
        fun Tab(title: String, target: String) {
            val active = s.mode == target
            Box(
                Modifier.fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (active) accent else Color.Transparent)
                    .clickable(enabled = enabled) { s.browse(target) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Label(
                    title,
                    color =
                        if (active) LocalNativePalette.current.onHighlight
                        else if (enabled) ink else muted,
                    size = 13,
                    bold = active,
                    singleLine = true,
                )
            }
        }
        Tab(t.tabAlbums, "albums")
        Tab(t.tabPlaylists, "playlists")
        Tab(t.tabArtists, "artists")
        Tab(t.tabFavorites, "favorites")
        if (s.mode == "search") {
            Box(
                Modifier.fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(accent)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Label(
                    t.tabSearchResults,
                    color = LocalNativePalette.current.onHighlight,
                    size = 13,
                    bold = true,
                    singleLine = true,
                )
            }
        }
    }
}

@Composable
private fun LibraryAndSortBar(s: NativeState) {
    if (!s.connected) return
    val t = LocalStrings.current
    val showLibraries = s.libraries.size > 1
    val showSort = s.mode == "albums"
    if (!showLibraries && !showSort) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showLibraries) {
            Label(t.labelLibrary, color = muted, size = 12, singleLine = true)
            for (lib in s.libraries) {
                FilterChip(
                    text = if (lib.id().isBlank()) t.allLibraries else lib.name(),
                    active = s.selectedLibrary.id() == lib.id(),
                    enabled = !s.busy,
                ) {
                    s.selectLibrary(lib)
                }
            }
        }
        if (showLibraries && showSort) {
            Box(Modifier.width(1.dp).height(16.dp).background(line))
        }
        if (showSort) {
            Label(t.labelSort, color = muted, size = 12, singleLine = true)
            for (sort in EmbyModels.AlbumSort.entries) {
                FilterChip(
                    text = t.albumSortLabel(sort),
                    active = s.albumSort == sort,
                    enabled = !s.busy,
                ) {
                    s.selectAlbumSort(sort)
                }
            }
        }
    }
}

@Composable
private fun Account(s: NativeState, wide: Boolean) {
    val t = LocalStrings.current
    var confirmForget by remember { mutableStateOf(false) }
    val submitLogin: () -> Unit = {
        if (!s.busy) {
            confirmForget = false
            s.login()
        }
    }
    Column(
        Modifier.fillMaxWidth().card().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(t.accountCardTitle, size = 15, bold = true, singleLine = true)
            Badge(t.badgeDpapi, accent, LocalNativePalette.current.selected)
        }
        Field(
            t.fieldServerAddress,
            s.address,
            placeholder = "https://emby.example.com",
            enabled = !s.busy && !s.restoring,
            onSubmit = submitLogin,
        ) {
            s.address = it
        }
        if (wide)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) {
                    Field(
                        t.fieldUsername,
                        s.username,
                        placeholder = t.placeholderUsername,
                        enabled = !s.busy && !s.restoring,
                        onSubmit = submitLogin,
                    ) {
                        s.username = it
                    }
                }
                Box(Modifier.weight(1f)) {
                    Field(
                        t.fieldPassword,
                        s.password,
                        placeholder =
                            if (s.connected) t.placeholderPasswordReconnect
                            else t.placeholderPasswordInitial,
                        secret = true,
                        enabled = !s.busy && !s.restoring,
                        onSubmit = submitLogin,
                    ) {
                        s.password = it
                    }
                }
            }
        else {
            Field(
                t.fieldUsername,
                s.username,
                placeholder = t.placeholderUsername,
                enabled = !s.busy && !s.restoring,
                onSubmit = submitLogin,
            ) {
                s.username = it
            }
            Field(
                t.fieldPassword,
                s.password,
                placeholder =
                    if (s.connected) t.placeholderPasswordReconnect
                    else t.placeholderPasswordInitial,
                secret = true,
                enabled = !s.busy && !s.restoring,
                onSubmit = submitLogin,
            ) {
                s.password = it
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.clip(RoundedCornerShape(6.dp))
                    .toggleable(s.allowHttp, enabled = !s.busy, role = Role.Checkbox) {
                        s.allowHttp = it
                    }
                    .padding(vertical = 4.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(18.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (s.allowHttp) accent else surface)
                        .border(1.dp, if (s.allowHttp) accent else muted, RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (s.allowHttp)
                        Label("✓", color = LocalNativePalette.current.onHighlight, size = 12)
                }
                Label(t.checkboxAllowHttp, size = 13)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action(t.btnLogoutForget, enabled = !s.busy) { confirmForget = true }
                Action(
                    if (s.busy && !s.connected) t.btnConnecting else t.btnConnectSave,
                    !s.busy,
                    primary = true,
                    onClick = submitLogin,
                )
            }
        }
        Label(
            s.displayCredentialStatus(t),
            color = if (s.credentialError) LocalNativePalette.current.error else muted,
            size = 12,
        )
        if (confirmForget)
            Row(
                Modifier.fillMaxWidth()
                    .clip(controlShape)
                    .background(LocalNativePalette.current.warningBackground)
                    .border(1.dp, LocalNativePalette.current.warning, controlShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(
                    t.confirmForgetPrompt,
                    Modifier.weight(1f),
                    color = LocalNativePalette.current.warning,
                    size = 13,
                    bold = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action(t.btnCancel) { confirmForget = false }
                    Action(t.btnConfirmForget, primary = true) {
                        confirmForget = false
                        s.logout()
                    }
                }
            }
    }
}

@Composable
private fun CollectionPanel(s: NativeState, modifier: Modifier) {
    val t = LocalStrings.current
    val headerTitle =
        when (s.mode) {
            "playlists" -> t.headerPlaylists
            "artists" -> t.headerArtists
            else -> t.headerAlbums
        }
    Column(modifier.card()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(headerTitle, size = 15, bold = true, singleLine = true)
            if (s.collections.isNotEmpty()) {
                Badge(t.badgeItemsCount(s.collections.size), muted, LocalNativePalette.current.input)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(line))
        if (s.collections.isEmpty())
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Label(
                        if (s.busy) t.emptyListLoading
                        else if (!s.connected) t.emptyListNotConnected else t.emptyListNone,
                        color = ink,
                        bold = true,
                    )
                    Label(
                        if (s.busy) t.emptyListLoadingDesc
                        else if (!s.connected) t.emptyListNotConnectedDesc else t.emptyListNoneDesc,
                        color = muted,
                        size = 12,
                    )
                }
            }
        else
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(s.collections) { _, item ->
                    val active = s.selectedCollectionId == item.id()
                    val subtitle =
                        if (item.kind() == "playlist") t.embyPlaylistLabel
                        else item.subtitle().ifBlank { t.unknownValue }
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(controlShape)
                            .background(
                                if (active) LocalNativePalette.current.selected
                                else Color.Transparent,
                            )
                            .clickable(enabled = !s.busy) { s.open(item) }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            Modifier.width(3.dp)
                                .height(28.dp)
                                .clip(pillShape)
                                .background(if (active) accent else Color.Transparent),
                        )
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Label(
                                item.name(),
                                color = if (active) accent else ink,
                                size = 14,
                                bold = active,
                                singleLine = true,
                            )
                            Label(
                                subtitle,
                                color = muted,
                                size = 12,
                                singleLine = true,
                            )
                        }
                        if (item.count() > 0) {
                            Badge(
                                t.badgeTracksCount(item.count()),
                                if (active) accent else muted,
                                if (active) surface else LocalNativePalette.current.input,
                            )
                        }
                    }
                }
            }
        if (s.more && s.mode != "search" && s.mode != "favorites") {
            Box(Modifier.fillMaxWidth().height(1.dp).background(subtleLine))
            Box(Modifier.fillMaxWidth().padding(8.dp)) {
                Action(t.btnLoadMore, !s.busy, modifier = Modifier.fillMaxWidth()) { s.next() }
            }
        }
    }
}

@Composable
private fun SongPanel(s: NativeState, modifier: Modifier, wide: Boolean) {
    val t = LocalStrings.current
    val singlePane = s.mode == "search" || s.mode == "favorites"
    Column(modifier.card()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.weight(1f).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Label(s.displaySelectionTitle(t), size = 15, bold = true, singleLine = true)
                Label(
                    if (s.songs.isEmpty()) t.songPanelEmptyHint
                    else t.songPanelCountHint(s.songs.size),
                    color = muted,
                    size = 12,
                    singleLine = true,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action(t.btnPlayAll, s.songs.isNotEmpty() && !s.busy) {
                    if (s.songs.isNotEmpty()) {
                        s.selected = 0
                        s.play()
                    }
                }
                Action(t.btnPlaySelected, s.selected in s.songs.indices && !s.busy, primary = true) {
                    s.play()
                }
            }
        }
        Row(
            Modifier.fillMaxWidth()
                .background(LocalNativePalette.current.input)
                .border(1.dp, subtleLine)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label("#", Modifier.width(28.dp), color = muted, size = 12, singleLine = true)
            Label(t.colTitle, Modifier.weight(1.3f), color = muted, size = 12, singleLine = true)
            if (wide) {
                Label(t.colArtist, Modifier.weight(.75f), color = muted, size = 12, singleLine = true)
                Label(t.colAlbum, Modifier.weight(.75f), color = muted, size = 12, singleLine = true)
            }
            Label(
                t.colDuration,
                Modifier.width(48.dp),
                color = muted,
                size = 12,
                singleLine = true,
                align = TextAlign.End,
            )
        }
        if (s.songs.isEmpty())
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Label(
                        if (s.busy) t.emptySongsLoading
                        else if (!s.connected) t.emptySongsWaiting
                        else if (s.mode == "search") t.emptySongsNoMatch
                        else if (s.mode == "favorites") t.emptySongsNoFavs
                        else if (s.selectedCollectionId.isNotEmpty()) t.emptySongsListEmpty
                        else t.emptySongsNoneSelected,
                        color = ink,
                        bold = true,
                    )
                    Label(
                        if (s.busy) t.emptySongsLoadingDesc
                        else if (!s.connected) t.emptySongsWaitingDesc
                        else if (s.mode == "search") t.emptySongsNoMatchDesc
                        else if (s.mode == "favorites") t.emptySongsNoFavsDesc
                        else if (s.selectedCollectionId.isNotEmpty()) t.emptySongsListEmptyDesc
                        else t.emptySongsNoneSelectedDesc,
                        color = muted,
                        size = 12,
                    )
                }
            }
        else
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
            ) {
                itemsIndexed(s.songs) { index, song ->
                    val active = s.selected == index
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (active) LocalNativePalette.current.selected
                                else Color.Transparent,
                            )
                            .combinedClickable(
                                onClick = { s.selected = index },
                                onDoubleClick = {
                                    s.selected = index
                                    s.play()
                                },
                            )
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Label(
                            if (active) "▶" else "${index + 1}",
                            Modifier.width(28.dp),
                            color = if (active) accent else muted,
                            size = if (active) 12 else 13,
                            bold = active,
                            singleLine = true,
                        )
                        if (wide) {
                            Label(
                                (if (song.favorite()) "♥ " else "") + song.title(),
                                Modifier.weight(1.3f),
                                color = if (active) accent else ink,
                                size = 14,
                                bold = active,
                                singleLine = true,
                            )
                            Label(
                                song.artist().ifBlank { t.unknownArtist },
                                Modifier.weight(.75f),
                                color = if (active) ink else muted,
                                size = 13,
                                singleLine = true,
                            )
                            Label(
                                song.album().ifBlank { t.unknownAlbum },
                                Modifier.weight(.75f),
                                color = muted,
                                size = 13,
                                singleLine = true,
                            )
                        } else {
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Label(
                                    (if (song.favorite()) "♥ " else "") + song.title(),
                                    color = if (active) accent else ink,
                                    size = 14,
                                    bold = active,
                                    singleLine = true,
                                )
                                Label(
                                    listOf(song.artist(), song.album())
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · "),
                                    color = muted,
                                    size = 12,
                                    singleLine = true,
                                )
                            }
                        }
                        Label(
                            "${song.durationMs() / 60000}:${(song.durationMs() / 1000 % 60).toString().padStart(2, '0')}",
                            Modifier.width(48.dp),
                            color = if (active) accent else muted,
                            size = 12,
                            singleLine = true,
                            align = TextAlign.End,
                        )
                    }
                    if (index < s.songs.lastIndex) {
                        Box(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 8.dp)
                                .height(1.dp)
                                .background(subtleLine),
                        )
                    }
                }
            }
        if (singlePane && s.more) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(subtleLine))
            Box(Modifier.fillMaxWidth().padding(8.dp)) {
                Action(t.btnLoadMoreSongs, !s.busy, modifier = Modifier.fillMaxWidth()) { s.next() }
            }
        }
    }
}

@Composable
private fun OptionCheckbox(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(controlShape)
            .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onToggle)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.padding(top = 2.dp)
                .size(18.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (checked) accent else surface)
                .border(1.dp, if (checked) accent else muted, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Label("✓", color = LocalNativePalette.current.onHighlight, size = 12, singleLine = true)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Label(title, color = if (enabled) ink else muted, size = 13, bold = true, singleLine = true)
            Label(subtitle, color = muted, size = 12)
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(controlShape)
            .background(LocalNativePalette.current.input)
            .border(1.dp, subtleLine, controlShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Label(label, color = muted, size = 12, singleLine = true)
        Label(value, color = ink, size = 16, bold = true, singleLine = true)
    }
}

private val syncTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

@Composable
private fun SyncConsolePanel(s: NativeState, wide: Boolean) {
    val t = LocalStrings.current
    val palette = LocalNativePalette.current
    var confirmClear by remember { mutableStateOf(false) }
    val bridgeReady = s.session.librarySyncAvailable()
    val lastSyncText =
        if (s.lastSyncEpochMs > 0L) syncTimeFormatter.format(Instant.ofEpochMilli(s.lastSyncEpochMs))
        else t.syncNever

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. 曲库同步总览卡片
        Column(
            Modifier.fillMaxWidth().card().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Label(t.syncConsoleTitle, size = 16, bold = true, singleLine = true)
                    Label(
                        t.syncConsoleSubtitle,
                        color = muted,
                        size = 12,
                    )
                }
                Badge(
                    if (bridgeReady) t.badgeBridgeReady else t.badgeQuickBrowseOnly,
                    if (bridgeReady) palette.success else palette.warning,
                    if (bridgeReady) palette.successBackground else palette.warningBackground,
                )
            }
            if (wide) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MetricTile(t.metricSyncedTracks, t.metricTracksValue(s.syncedTracksCount), Modifier.weight(1f))
                    MetricTile(t.metricSyncedArtists, t.metricArtistsValue(s.syncedArtistsCount), Modifier.weight(1f))
                    MetricTile(t.metricSyncedPlaylists, t.metricPlaylistsValue(s.syncedPlaylistsCount), Modifier.weight(1f))
                    MetricTile(t.metricLastSync, lastSyncText, Modifier.weight(1.2f))
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetricTile(t.metricTracksShort, "${s.syncedTracksCount}", Modifier.weight(1f))
                    MetricTile(t.metricArtistsShort, "${s.syncedArtistsCount}", Modifier.weight(1f))
                    MetricTile(t.metricPlaylistsShort, "${s.syncedPlaylistsCount}", Modifier.weight(1f))
                }
                Label(t.labelLastSyncCompact(lastSyncText), color = muted, size = 12, singleLine = true)
            }
            Row(
                Modifier.fillMaxWidth()
                    .clip(controlShape)
                    .background(
                        if (s.syncError) palette.errorBackground
                        else if (s.syncing) palette.selected
                        else palette.input,
                    )
                    .border(1.dp, if (s.syncError) palette.error else subtleLine, controlShape)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(
                    if (s.syncError) "!" else if (s.syncing) "◌" else "●",
                    color = if (s.syncError) palette.error else if (s.syncing) accent else palette.success,
                    size = 12,
                    bold = true,
                    singleLine = true,
                )
                Label(
                    s.displaySyncStatus(t),
                    Modifier.weight(1f),
                    color = if (s.syncError) palette.error else if (s.syncing) accent else ink,
                    size = 12,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Action(
                    if (s.syncing) t.btnSyncing else t.btnSyncNow,
                    enabled = s.connected && !s.syncing && bridgeReady,
                    primary = true,
                ) {
                    confirmClear = false
                    s.syncNow(automatic = false)
                }
                Action(
                    t.btnClearImported,
                    enabled =
                        !s.syncing &&
                            bridgeReady &&
                            (s.syncedTracksCount > 0 || s.syncedPlaylistsCount > 0),
                ) {
                    confirmClear = true
                }
                if (s.connected && s.isEmbyAdmin && s.enableAdminActions) {
                    Action(
                        if (s.refreshingEmbyLibrary) t.btnRefreshingEmbyLibrary
                        else t.btnRefreshEmbyLibrary,
                        enabled = !s.syncing && !s.refreshingEmbyLibrary,
                    ) {
                        s.refreshEmbyLibrary()
                    }
                }
            }
            // 磁盘缓存占用可视化条 + 数据目录快捷入口
            Row(
                Modifier.fillMaxWidth()
                    .clip(controlShape)
                    .background(palette.input)
                    .border(1.dp, subtleLine, controlShape)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(
                    t.cacheUsageSummary(
                        s.audioCacheBytes,
                        s.audioCacheCapacityBytes,
                        s.artworkCacheBytes,
                        s.artworkCacheCapacityBytes,
                    ),
                    Modifier.weight(1f).padding(end = 8.dp),
                    color = muted,
                    size = 12,
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action(t.btnOpenDataDir) { s.openDataDirectory() }
                    Action(t.btnClearCache) { s.clearCache() }
                }
            }
            if (confirmClear) {
                Row(
                    Modifier.fillMaxWidth()
                        .clip(controlShape)
                        .background(palette.warningBackground)
                        .border(1.dp, palette.warning, controlShape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Label(
                        t.confirmClearPrompt,
                        Modifier.weight(1f).padding(end = 10.dp),
                        color = palette.warning,
                        size = 12,
                        bold = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Action(t.btnCancel) { confirmClear = false }
                        Action(t.btnConfirmClear, primary = true) {
                            confirmClear = false
                            s.clearImportedLibrary()
                        }
                    }
                }
            }
        }

        // 2. 同步范围与双向同步选项卡片
        Column(
            Modifier.fillMaxWidth().card().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label(t.optionsCardTitle, size = 15, bold = true, singleLine = true)
            if (s.libraries.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Label(
                        t.optionsSelectLibrariesHint,
                        color = muted,
                        size = 12,
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            text = t.allLibraries,
                            active = s.selectedSyncLibraryIds.isEmpty(),
                            enabled = !s.syncing,
                        ) {
                            s.toggleSyncLibrary("")
                        }
                        for (lib in s.libraries) {
                            if (lib.id().isBlank()) continue
                            FilterChip(
                                text = lib.name(),
                                active = s.selectedSyncLibraryIds.contains(lib.id()),
                                enabled = !s.syncing,
                            ) {
                                s.toggleSyncLibrary(lib.id())
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(subtleLine))
            }
            OptionCheckbox(
                title = t.optAutoSyncTitle,
                subtitle = t.optAutoSyncDesc,
                checked = s.autoSyncOnStartup,
                enabled = !s.syncing,
            ) {
                s.setAutoSyncOnStartupOption(it)
            }
            // 后台定时增量同步间隔选择
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Label(t.optScheduledSyncTitle, color = ink, size = 13, bold = true, singleLine = true)
                Label(t.optScheduledSyncDesc, color = muted, size = 12)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        text = t.intervalOff,
                        active = s.autoSyncIntervalMinutes == 0,
                        enabled = !s.syncing,
                    ) {
                        s.setAutoSyncIntervalOption(0)
                    }
                    FilterChip(
                        text = t.interval30m,
                        active = s.autoSyncIntervalMinutes == 30,
                        enabled = !s.syncing,
                    ) {
                        s.setAutoSyncIntervalOption(30)
                    }
                    FilterChip(
                        text = t.interval60m,
                        active = s.autoSyncIntervalMinutes == 60,
                        enabled = !s.syncing,
                    ) {
                        s.setAutoSyncIntervalOption(60)
                    }
                }
            }
            OptionCheckbox(
                title = t.optArtistCoversTitle,
                subtitle = t.optArtistCoversDesc,
                checked = s.syncArtistCovers,
                enabled = !s.syncing,
            ) {
                s.setSyncArtistCoversOption(it)
            }
            OptionCheckbox(
                title = t.optFavPlaylistTitle,
                subtitle = t.optFavPlaylistDesc,
                checked = s.syncFavoritesAsPlaylist,
                enabled = !s.syncing,
            ) {
                s.setSyncFavoritesAsPlaylistOption(it)
            }
            OptionCheckbox(
                title = t.optRecentPlaylistTitle,
                subtitle = t.optRecentPlaylistDesc,
                checked = s.syncRecentAsPlaylist,
                enabled = !s.syncing,
            ) {
                s.setSyncRecentAsPlaylistOption(it)
            }
            OptionCheckbox(
                title = t.optEmbyLyricsTitle,
                subtitle = t.optEmbyLyricsDesc,
                checked = s.enableEmbyLyrics,
                enabled = !s.syncing,
            ) {
                s.setEnableEmbyLyricsOption(it)
            }
            OptionCheckbox(
                title = t.optBiSyncTitle,
                subtitle = t.optBiSyncDesc,
                checked = s.bidirectionalSync,
                enabled = !s.syncing,
            ) {
                s.setBidirectionalSyncOption(it)
            }
            OptionCheckbox(
                title = t.optAutoPushTitle,
                subtitle = t.optAutoPushDesc,
                checked = s.autoPushNewPlaylists,
                enabled = !s.syncing && s.bidirectionalSync,
            ) {
                s.setAutoPushNewPlaylistsOption(it)
            }
            OptionCheckbox(
                title = t.optAdminActionsTitle,
                subtitle =
                    if (s.connected && !s.isEmbyAdmin) t.optAdminActionsNotAdminDesc
                    else t.optAdminActionsDesc,
                checked = s.enableAdminActions && (!s.connected || s.isEmbyAdmin),
                enabled = !s.syncing && (!s.connected || s.isEmbyAdmin),
            ) {
                s.setEnableAdminActionsOption(it)
            }
        }

        // 3. SPW 新建歌单手动推送到 Emby
        Column(
            Modifier.fillMaxWidth().card().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Label(t.pushCardTitle, size = 15, bold = true, singleLine = true)
                    Label(
                        t.pushCardDesc,
                        color = muted,
                        size = 12,
                    )
                }
                Action(
                    t.btnRefreshPlaylists,
                    enabled = !s.syncing && bridgeReady,
                ) {
                    s.refreshPushablePlaylists()
                }
            }
            if (s.pushablePlaylists.isEmpty()) {
                Label(
                    if (!bridgeReady) t.pushBridgeUnavailable else t.pushEmptyHint,
                    color = muted,
                    size = 12,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (pl in s.pushablePlaylists) {
                        val pushing = s.pushingPlaylistId == pl.id()
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(controlShape)
                                .background(palette.input)
                                .border(1.dp, subtleLine, controlShape)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                Modifier.weight(1f).padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Label(pl.title(), size = 13, bold = true, singleLine = true)
                                Label(
                                    t.pushTrackCount(pl.trackIds().size),
                                    color = muted,
                                    size = 12,
                                    singleLine = true,
                                )
                            }
                            Action(
                                if (pushing) t.btnPushing else t.btnPushToEmby,
                                enabled = s.connected && !s.syncing && s.pushingPlaylistId.isEmpty(),
                                primary = true,
                            ) {
                                s.pushPlaylist(pl.id())
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBar(s: NativeState) {
    val t = LocalStrings.current
    val palette = LocalNativePalette.current
    val bg =
        if (s.error) palette.errorBackground else if (s.busy || s.syncing) palette.selected else palette.input
    val fg = if (s.error) palette.error else if (s.busy || s.syncing) accent else muted
    val rawStatus = s.displayStatus(t)
    val displayText =
        if ((s.busy || s.syncing) && s.statusOverride == null) t.statusProcessingPrefix + rawStatus
        else rawStatus
    Row(
        Modifier.fillMaxWidth()
            .clip(controlShape)
            .background(bg)
            .border(1.dp, if (s.error) palette.error else subtleLine, controlShape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(
                if (s.error) "!" else if (s.busy || s.syncing) "◌" else "●",
                color = fg,
                size = 12,
                bold = true,
                singleLine = true,
            )
            Label(
                displayText,
                color = fg,
                size = 12,
                singleLine = true,
            )
        }
        Label(
            t.statusBarTip,
            color = muted,
            size = 12,
            singleLine = true,
        )
    }
}

@Composable
private fun Page(s: NativeState) {
    val t = LocalStrings.current
    val palette = LocalNativePalette.current
    val singlePane = s.mode == "search" || s.mode == "favorites"
    BoxWithConstraints(Modifier.fillMaxSize().background(background)) {
        val wide = maxWidth >= 720.dp
        val viewportHeight = maxHeight
        val compact = !s.showQuickBrowse || s.showAccount || !wide || viewportHeight < 560.dp
        val scrollPanelHeight = (viewportHeight - 280.dp).coerceAtLeast(320.dp)
        val scrollState = rememberScrollState()
        val containerModifier =
            Modifier.fillMaxSize()
                .then(if (compact) Modifier.verticalScroll(scrollState) else Modifier)
                .padding(horizontal = if (wide) 24.dp else 14.dp)
                .padding(top = 18.dp, bottom = 92.dp)
        Column(
            containerModifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Label("Emby", size = 24, bold = true, singleLine = true)
                    if (s.restoring) {
                        Badge(t.badgeRestoring, accent, palette.selected)
                    } else if (s.connected) {
                        val suffix =
                            listOf(s.username, s.serverSummary)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                        Badge(
                            t.badgeConnected + (if (suffix.isNotBlank()) " · $suffix" else ""),
                            palette.success,
                            palette.successBackground,
                        )
                    } else {
                        Badge(t.badgeDisconnected, muted, palette.input)
                    }
                    if (s.connected && !s.showAccount && s.address.isNotBlank() && wide) {
                        Label(s.address, color = muted, size = 12, singleLine = true)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action(
                        if (s.showQuickBrowse) t.btnSyncConsole else t.btnQuickBrowse,
                        enabled = true,
                    ) {
                        s.showQuickBrowse = !s.showQuickBrowse
                    }
                    if (s.connected && s.showQuickBrowse) {
                        Action(t.btnRefresh, enabled = !s.busy) {
                            if (s.mode == "search") s.search() else s.browse(s.mode)
                        }
                    }
                    Action(t.btnClearCache) { s.clearCache() }
                    Action(
                        if (s.showAccount && s.connected) t.btnCollapseAccount else t.btnManageAccount,
                        primary = !s.connected && !s.showAccount,
                    ) {
                        s.accountExpanded = !s.accountExpanded
                    }
                }
            }
            if (NativeUiHost.sidebarUnavailable) {
                Row(
                    Modifier.fillMaxWidth()
                        .clip(controlShape)
                        .background(palette.warningBackground)
                        .border(1.dp, palette.warning, controlShape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Label(
                        t.sidebarUnavailableNotice,
                        color = palette.warning,
                        size = 12,
                        singleLine = true,
                    )
                }
            }
            if (s.showAccount) Account(s, wide)
            else if (s.connected && (s.credentialError || s.credentialSaving))
                Label(
                    s.displayCredentialStatus(t),
                    color = if (s.credentialError) palette.error else muted,
                    size = 12,
                    singleLine = true,
                )
            if (!s.showQuickBrowse) {
                SyncConsolePanel(s, wide)
                StatusBar(s)
            } else {
                if (wide) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ModeTabs(s)
                        SearchBar(s, Modifier.weight(1f))
                    }
                } else {
                    ModeTabs(s)
                    SearchBar(s, Modifier.fillMaxWidth())
                }
                LibraryAndSortBar(s)
                StatusBar(s)
                if (wide) {
                    val rowModifier =
                        if (compact) Modifier.fillMaxWidth().height(scrollPanelHeight)
                        else Modifier.fillMaxWidth().weight(1f)
                    Row(
                        rowModifier,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!singlePane) {
                            CollectionPanel(s, Modifier.weight(1f).fillMaxHeight())
                        }
                        SongPanel(
                            s,
                            Modifier.weight(if (singlePane) 1f else 2.3f).fillMaxHeight(),
                            true,
                        )
                    }
                } else {
                    if (!singlePane) {
                        CollectionPanel(s, Modifier.fillMaxWidth().height(210.dp))
                    }
                    SongPanel(s, Modifier.fillMaxWidth().height(360.dp), false)
                }
            }
        }
    }
}
