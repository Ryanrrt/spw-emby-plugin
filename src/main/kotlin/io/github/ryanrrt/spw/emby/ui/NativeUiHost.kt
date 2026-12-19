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
import io.github.ryanrrt.spw.emby.model.EmbyModels
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
                val palette = HostTheme.read()
                if (palette != null)
                    CompositionLocalProvider(LocalNativePalette provides palette) { Page(current) }
                else
                    Box(Modifier.fillMaxSize().background(Color(0xff20242c)).padding(24.dp)) {
                        BasicText(
                            "当前宿主主题不可用，无法显示 Emby 页面。请重启插件或检查宿主兼容性。",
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
                                "搜索歌曲、艺术家或专辑（按 Enter 搜索）",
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
        Action("搜索", canSearch, primary = true) { s.search() }
    }
}

@Composable
private fun ModeTabs(s: NativeState) {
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
        Tab("专辑", "albums")
        Tab("歌单", "playlists")
        Tab("艺术家", "artists")
        Tab("收藏", "favorites")
        if (s.mode == "search") {
            Box(
                Modifier.fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(accent)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Label(
                    "搜索结果",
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
    val showLibraries = s.libraries.size > 1
    val showSort = s.mode == "albums"
    if (!showLibraries && !showSort) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showLibraries) {
            Label("音乐库", color = muted, size = 12, singleLine = true)
            for (lib in s.libraries) {
                FilterChip(
                    text = lib.name(),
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
            Label("排序", color = muted, size = 12, singleLine = true)
            for (sort in EmbyModels.AlbumSort.entries) {
                FilterChip(
                    text = sort.label,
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
            Label("Emby 账户与服务器连接", size = 15, bold = true, singleLine = true)
            Badge("DPAPI 令牌加密", accent, LocalNativePalette.current.selected)
        }
        Field(
            "Emby 服务器地址（支持根路径或反代子路径，如 /emby）",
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
                        "用户名",
                        s.username,
                        placeholder = "输入 Emby 用户名",
                        enabled = !s.busy && !s.restoring,
                        onSubmit = submitLogin,
                    ) {
                        s.username = it
                    }
                }
                Box(Modifier.weight(1f)) {
                    Field(
                        "密码",
                        s.password,
                        placeholder = if (s.connected) "重新登录或切换账号时输入密码" else "输入登录密码（允许空密码账号）",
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
                "用户名",
                s.username,
                placeholder = "输入 Emby 用户名",
                enabled = !s.busy && !s.restoring,
                onSubmit = submitLogin,
            ) {
                s.username = it
            }
            Field(
                "密码",
                s.password,
                placeholder = if (s.connected) "重新登录或切换账号时输入密码" else "输入登录密码（允许空密码账号）",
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
                Label("明确允许 HTTP（仅用于可信局域网，如 http://192.168.x.x:8096）", size = 13)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("退出并忘记", enabled = !s.busy) { confirmForget = true }
                Action(
                    if (s.busy && !s.connected) "正在连接…" else "连接并保存",
                    !s.busy,
                    primary = true,
                    onClick = submitLogin,
                )
            }
        }
        Label(
            s.credentialStatus,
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
                    "确认退出此 Emby 账户并清除本设备保存的加密会话？",
                    Modifier.weight(1f),
                    color = LocalNativePalette.current.warning,
                    size = 13,
                    bold = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action("取消") { confirmForget = false }
                    Action("确认忘记", primary = true) {
                        confirmForget = false
                        s.logout()
                    }
                }
            }
    }
}

@Composable
private fun CollectionPanel(s: NativeState, modifier: Modifier) {
    val headerTitle =
        when (s.mode) {
            "playlists" -> "歌单列表"
            "artists" -> "艺术家列表"
            else -> "专辑列表"
        }
    Column(modifier.card()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(headerTitle, size = 15, bold = true, singleLine = true)
            if (s.collections.isNotEmpty()) {
                Badge("${s.collections.size} 项", muted, LocalNativePalette.current.input)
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
                        if (s.busy) "正在加载列表…" else if (!s.connected) "尚未连接 Emby" else "暂无可用内容",
                        color = ink,
                        bold = true,
                    )
                    Label(
                        if (s.busy) "请稍候，正在从 Emby 服务器获取数据"
                        else if (!s.connected) "完成上方账户连接后即可浏览专辑、歌单与艺术家" else "当前分类下没有找到条目",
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
                                item.subtitle().ifBlank { "未知" },
                                color = muted,
                                size = 12,
                                singleLine = true,
                            )
                        }
                        if (item.count() > 0) {
                            Badge(
                                "${item.count()} 首",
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
                Action("加载更多", !s.busy, modifier = Modifier.fillMaxWidth()) { s.next() }
            }
        }
    }
}

@Composable
private fun SongPanel(s: NativeState, modifier: Modifier, wide: Boolean) {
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
                Label(s.selectionTitle, size = 15, bold = true, singleLine = true)
                Label(
                    if (s.songs.isEmpty()) "选择专辑、歌单、艺术家、收藏或搜索以查看曲目"
                    else "共 ${s.songs.size} 首歌曲 · 双击曲目可直接播放",
                    color = muted,
                    size = 12,
                    singleLine = true,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("播放全部", s.songs.isNotEmpty() && !s.busy) {
                    if (s.songs.isNotEmpty()) {
                        s.selected = 0
                        s.play()
                    }
                }
                Action("播放选中", s.selected in s.songs.indices && !s.busy, primary = true) {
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
            Label("标题", Modifier.weight(1.3f), color = muted, size = 12, singleLine = true)
            if (wide) {
                Label("艺术家", Modifier.weight(.75f), color = muted, size = 12, singleLine = true)
                Label("专辑", Modifier.weight(.75f), color = muted, size = 12, singleLine = true)
            }
            Label(
                "时长",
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
                        if (s.busy) "正在加载歌曲…"
                        else if (!s.connected) "等待连接 Emby 音乐库"
                        else if (s.mode == "search") "未找到匹配的歌曲"
                        else if (s.mode == "favorites") "暂无收藏歌曲"
                        else if (s.selectedCollectionId.isNotEmpty()) "此列表暂无歌曲" else "尚未选择列表项",
                        color = ink,
                        bold = true,
                    )
                    Label(
                        if (s.busy) "正在请求曲目详情，请稍候"
                        else if (!s.connected) "连接 Emby 服务器后即可浏览并播放歌曲"
                        else if (s.mode == "search") "请尝试更换关键词重新搜索"
                        else if (s.mode == "favorites") "在 Emby 中将喜欢的歌曲标为收藏后会在此显示"
                        else if (s.selectedCollectionId.isNotEmpty()) "该条目中不包含可播放的音轨"
                        else "从左侧列表点击任意专辑、歌单或艺术家以加载曲目",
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
                                song.artist().ifBlank { "未知艺术家" },
                                Modifier.weight(.75f),
                                color = if (active) ink else muted,
                                size = 13,
                                singleLine = true,
                            )
                            Label(
                                song.album().ifBlank { "未知专辑" },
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
                Action("加载更多歌曲", !s.busy, modifier = Modifier.fillMaxWidth()) { s.next() }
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
    val palette = LocalNativePalette.current
    var confirmClear by remember { mutableStateOf(false) }
    val bridgeReady = s.session.librarySyncAvailable()
    val lastSyncText =
        if (s.lastSyncEpochMs > 0L) syncTimeFormatter.format(Instant.ofEpochMilli(s.lastSyncEpochMs))
        else "尚未同步"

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
                    Label("Emby → SPW 原生曲库同步", size = 16, bold = true, singleLine = true)
                    Label(
                        "像本地曲库一样在 SPW 的「歌曲 / 专辑 / 艺术家 / 歌单 / 收藏」原生界面浏览与播放 Emby 音乐。",
                        color = muted,
                        size = 12,
                    )
                }
                Badge(
                    if (bridgeReady) "原生曲库桥接就绪" else "仅在线快览模式",
                    if (bridgeReady) palette.success else palette.warning,
                    if (bridgeReady) palette.successBackground else palette.warningBackground,
                )
            }
            if (wide) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MetricTile("已同步歌曲", "${s.syncedTracksCount} 首", Modifier.weight(1f))
                    MetricTile("已同步艺术家", "${s.syncedArtistsCount} 位", Modifier.weight(1f))
                    MetricTile("已同步歌单", "${s.syncedPlaylistsCount} 个", Modifier.weight(1f))
                    MetricTile("上次同步时间", lastSyncText, Modifier.weight(1.2f))
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetricTile("歌曲", "${s.syncedTracksCount}", Modifier.weight(1f))
                    MetricTile("艺术家", "${s.syncedArtistsCount}", Modifier.weight(1f))
                    MetricTile("歌单", "${s.syncedPlaylistsCount}", Modifier.weight(1f))
                }
                Label("上次同步：$lastSyncText", color = muted, size = 12, singleLine = true)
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
                    s.syncStatus,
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
                    if (s.syncing) "正在同步…" else "立即同步到 SPW 曲库",
                    enabled = s.connected && !s.syncing && bridgeReady,
                    primary = true,
                ) {
                    confirmClear = false
                    s.syncNow(automatic = false)
                }
                Action(
                    "清除已导入曲库",
                    enabled =
                        !s.syncing &&
                            bridgeReady &&
                            (s.syncedTracksCount > 0 || s.syncedPlaylistsCount > 0),
                ) {
                    confirmClear = true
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
                        "确认从 SPW 曲库移除所有由 Emby 导入的歌曲与同步歌单？（绝不删除任何本地音乐文件或自建歌单）",
                        Modifier.weight(1f).padding(end = 10.dp),
                        color = palette.warning,
                        size = 12,
                        bold = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Action("取消") { confirmClear = false }
                        Action("确认清除", primary = true) {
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
            Label("同步范围与双向同步选项", size = 15, bold = true, singleLine = true)
            if (s.libraries.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Label(
                        "选择要同步的 Emby 音乐库（不勾选具体库即同步全部音乐库）",
                        color = muted,
                        size = 12,
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            text = "全部音乐库",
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
                title = "启动时自动增量同步",
                subtitle = "SPW 启动并恢复 Emby 会话后自动同步新增歌曲、封面更新、收藏状态与已删除条目。",
                checked = s.autoSyncOnStartup,
                enabled = !s.syncing,
            ) {
                s.setAutoSyncOnStartupOption(it)
            }
            OptionCheckbox(
                title = "同步艺术家头图与红心",
                subtitle = "从 Emby 拉取艺术家照片与收藏状态并写入 SPW 艺术家页，自动保护你手动编辑过的头图。",
                checked = s.syncArtistCovers,
                enabled = !s.syncing,
            ) {
                s.setSyncArtistCoversOption(it)
            }
            OptionCheckbox(
                title = "将 Emby 红心歌曲同步为「Emby 收藏」歌单",
                subtitle = "将 Emby 中标红心的歌曲自动导入为 SPW 原生歌单「Emby 收藏」；在该歌单内增删歌曲也会自动双向同步 Emby 红心。",
                checked = s.syncFavoritesAsPlaylist,
                enabled = !s.syncing,
            ) {
                s.setSyncFavoritesAsPlaylistOption(it)
            }
            OptionCheckbox(
                title = "启用红心与歌单双向同步",
                subtitle = "在 SPW 原生界面对 Emby 歌曲/艺术家点红心，或向已同步歌单增删曲目时，自动写回 Emby 服务器。",
                checked = s.bidirectionalSync,
                enabled = !s.syncing,
            ) {
                s.setBidirectionalSyncOption(it)
            }
            OptionCheckbox(
                title = "自动推送新建的纯 Emby 歌单",
                subtitle = "在 SPW 中新建且全部由 Emby 歌曲组成的歌单将自动创建到 Emby 并开启双向同步。",
                checked = s.autoPushNewPlaylists,
                enabled = !s.syncing && s.bidirectionalSync,
            ) {
                s.setAutoPushNewPlaylistsOption(it)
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
                    Label("推送 SPW 歌单到 Emby", size = 15, bold = true, singleLine = true)
                    Label(
                        "在 SPW 中组建的歌单如果包含 Emby 曲目，可在此一键推送到 Emby 服务器并保持双向同步。",
                        color = muted,
                        size = 12,
                    )
                }
                Action(
                    "刷新歌单",
                    enabled = !s.syncing && bridgeReady,
                ) {
                    s.refreshPushablePlaylists()
                }
            }
            if (s.pushablePlaylists.isEmpty()) {
                Label(
                    if (!bridgeReady) "原生曲库桥接不可用。"
                    else "暂无待推送的本地 SPW 歌单（已在 SPW 创建新歌单并加入 Emby 歌曲后，点击「刷新歌单」即可看到）。",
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
                                Label("包含 ${pl.trackIds().size} 首歌曲", color = muted, size = 12, singleLine = true)
                            }
                            Action(
                                if (pushing) "推送中…" else "推送到 Emby",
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
    val palette = LocalNativePalette.current
    val bg =
        if (s.error) palette.errorBackground else if (s.busy || s.syncing) palette.selected else palette.input
    val fg = if (s.error) palette.error else if (s.busy || s.syncing) accent else muted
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
                (if ((s.busy || s.syncing) && !s.status.startsWith("正在")) "正在处理 · " else "") + s.status,
                color = fg,
                size = 12,
                singleLine = true,
            )
        }
        Label(
            "同步后请在 SPW 原生歌曲/专辑/艺术家/歌单页浏览播放（兼容歌词插件）",
            color = muted,
            size = 12,
            singleLine = true,
        )
    }
}

@Composable
private fun Page(s: NativeState) {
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
                        Badge("正在恢复会话…", accent, palette.selected)
                    } else if (s.connected) {
                        val suffix =
                            listOf(s.username, s.serverSummary)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                        Badge(
                            "● 已连接" + (if (suffix.isNotBlank()) " · $suffix" else ""),
                            palette.success,
                            palette.successBackground,
                        )
                    } else {
                        Badge("○ 未连接", muted, palette.input)
                    }
                    if (s.connected && !s.showAccount && s.address.isNotBlank() && wide) {
                        Label(s.address, color = muted, size = 12, singleLine = true)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action(
                        if (s.showQuickBrowse) "同步控制台" else "在线快览",
                        enabled = true,
                    ) {
                        s.showQuickBrowse = !s.showQuickBrowse
                    }
                    if (s.connected && s.showQuickBrowse) {
                        Action("刷新", enabled = !s.busy) {
                            if (s.mode == "search") s.search() else s.browse(s.mode)
                        }
                    }
                    Action("清理缓存") { s.session.clearCache { s.status = it } }
                    Action(
                        if (s.showAccount && s.connected) "收起账户" else "账户管理",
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
                        "主菜单入口不可用，仍可通过模组配置使用 Emby。",
                        color = palette.warning,
                        size = 12,
                        singleLine = true,
                    )
                }
            }
            if (s.showAccount) Account(s, wide)
            else if (s.connected && (s.credentialError || s.credentialStatus.startsWith("正在")))
                Label(
                    s.credentialStatus,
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
