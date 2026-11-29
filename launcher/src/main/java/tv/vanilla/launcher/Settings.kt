@file:OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package tv.vanilla.launcher

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.*
import kotlinx.coroutines.delay

private val SECTIONS = linkedMapOf("look" to "Look", "layout" to "Layout", "widgets" to "Widgets", "ha" to "Home Assistant", "system" to "System")
private val PANEL = Color(0xF20B0D12)

/** Home settings on the TV. The menu is see-through on the right so theme changes show behind it. */
@Composable
fun HomeSettings(a: MainActivity, onEditLayout: () -> Unit, onAdvanced: () -> Unit, onClose: () -> Unit) {
    var section by remember { mutableStateOf("look") }
    var pickWall by remember { mutableStateOf(false) }
    if (pickWall) WallPicker(a) { pickWall = false }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val theme = a.theme
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.End) {
            Column(Modifier.width(184.dp).fillMaxHeight().background(PANEL).padding(horizontal = 12.dp, vertical = 28.dp)) {
                Text("Settings", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp, bottom = 14.dp))
                SECTIONS.entries.forEachIndexed { i, (id, label) ->
                    NavRow(label, section == id, theme, if (i == 0) Modifier.focusRequester(first) else Modifier) { section = id }
                }
            }
            LazyColumn(
                Modifier.width(440.dp).fillMaxHeight().background(Color(0xE60B0D12)),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                when (section) {
                    "look" -> lookSection(a, theme) { pickWall = true }
                    "layout" -> layoutSection(a, theme, onEditLayout)
                    "widgets" -> widgetsSection(a, theme)
                    "ha" -> haSection(a, theme)
                    "system" -> systemSection(a, theme, onAdvanced, onClose)
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.heading(text: String, sub: String = "") = item {
    Column(Modifier.padding(top = 10.dp, bottom = 2.dp)) {
        Text(text.uppercase(), color = Color(0xB3FFFFFF), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        if (sub.isNotBlank()) Text(sub, color = Color(0x80FFFFFF), fontSize = 11.sp)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.lookSection(a: MainActivity, theme: VanillaTheme, onWallpaper: () -> Unit) {
    val look = a.look.value
    val current = look.theme ?: a.config.value?.themeName ?: "glass"
    heading("Theme", "Changes show behind this menu as you move.")
    item {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            themes.forEach { (name, t) -> ThemeCard(t, name == current) { a.setLook(look.copy(theme = name)) } }
        }
    }
    heading("Accent color")
    item {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            ACCENTS.forEach { hex ->
                val c = if (hex.isBlank()) (themes[current] ?: theme).accent else Color(android.graphics.Color.parseColor(hex))
                Surface(
                    onClick = { a.setLook(look.copy(accent = hex)) },
                    shape = ClickableSurfaceDefaults.shape(CircleShape),
                    colors = ClickableSurfaceDefaults.colors(containerColor = c, focusedContainerColor = c),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(BorderStroke(2.dp, if ((look.accent ?: "") == hex) Color.White else Color.Transparent), shape = CircleShape),
                        focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = CircleShape),
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.2f),
                    modifier = Modifier.size(26.dp),
                ) { if (hex.isBlank()) Text("A", color = Color.Black, fontSize = 11.sp, modifier = Modifier.align(Alignment.Center)) }
            }
        }
    }
    heading("Wallpaper", "Landscapes drawn on this TV in your theme's colors.")
    item { SetRow("Wallpaper", Scenery.label(look.wallpaper), theme, onWallpaper) }
    heading("App icons")
    item { SetRow("Icon size", ICON_SIZES[look.iconSize] ?: "Small", theme) { a.setLook(look.copy(iconSize = ICON_SIZES.keys.toList().let { it[(it.indexOf(look.iconSize) + 1) % it.size] })) } }
    item { SetRow("Icon style", ICON_STYLES[a.iconStyle] ?: "Original", theme) { a.cycleIconStyle() } }
    heading("Widgets", "How widget cards look on Home.")
    item { SetRow("Card style", CARD_STYLES[look.cards] ?: "Theme", theme) { a.setLook(look.copy(cards = CARD_STYLES.after(look.cards))) } }
    item { SetRow("Corners", CORNERS[look.corners] ?: "Theme", theme) { a.setLook(look.copy(corners = CORNERS.after(look.corners))) } }
    item { SetRow("Spacing", SPACINGS[look.spacing] ?: "Normal", theme) { a.setLook(look.copy(spacing = SPACINGS.after(look.spacing))) } }
    item { SetRow("Widget titles", if (look.titles) "Shown" else "Hidden", theme) { a.setLook(look.copy(titles = !look.titles)) } }
}

private fun androidx.compose.foundation.lazy.LazyListScope.layoutSection(a: MainActivity, theme: VanillaTheme, onEditLayout: () -> Unit) {
    val look = a.look.value
    val grid = a.preset == "grid"
    heading("Home layout")
    item {
        SetRow("Layout", LAYOUTS[a.preset] ?: "Widgets", theme) {
            val keys = LAYOUTS.keys.toList()
            a.setLook(look.copy(preset = keys[(keys.indexOf(a.preset) + 1) % keys.size]))
        }
    }
    if (grid) item { SetRow("Edit layout", "Move and resize widgets", theme, onClick = onEditLayout) }
    heading("Smart layouts")
    item { SetRow("Game day mode", if (look.gameDay) "On: Home becomes a game hub while your team plays" else "Off", theme) { a.setLook(look.copy(gameDay = !look.gameDay)) } }
    item {
        SetRow("Layouts by time of day", if (look.timeOfDay) "On: editing now changes the ${PERIODS[a.period.value]} layout" else "Off", theme) {
            a.setLook(look.copy(timeOfDay = !look.timeOfDay))
        }
    }
    item { SetRow("Reset layout", "Go back to the setup app's layout", theme) { a.resetLayout() } }
    val peers = a.rooms.peers.value.filter { !it.offline }
    heading("Copy from another TV", if (peers.isEmpty()) "Other Vanilla TVs show up here when they're on." else "Takes that TV's theme, layout and dock.")
    if (peers.isNotEmpty()) item { SetRow("Include Live TV favorites and look", if (a.copyLive.value) "On" else "Off", theme) { a.setCopyLive(!a.copyLive.value) } }
    peers.forEach { p -> item("copy-${p.service}") { SetRow("Copy from ${roomLabel(p, peers)}", "Replaces this TV's Home", theme) { a.copyHomeFrom(p) } } }
}

private fun androidx.compose.foundation.lazy.LazyListScope.widgetsSection(a: MainActivity, theme: VanillaTheme) {
    heading("Widgets", "Turn widgets on or off. Hold OK on a widget on Home to move or resize it.")
    CATALOG.forEach { w ->
        item(w.id) {
            val on = a.widgetOn(w.id)
            SetRow(w.name, if (on) "On" else "Off", theme) {
                if (on) a.setCells(a.cells.filter { it.id != w.id })
                else {
                    if (a.preset != "grid") a.setLook(a.look.value.copy(preset = "grid"))
                    val next = placeNew(a.cells, w)
                    if (next == null) Toast.makeText(a, "No room left. Remove a widget first.", Toast.LENGTH_SHORT).show()
                    else a.setCells(next)
                }
            }
        }
    }
}

private val HA_DOMAINS = linkedMapOf(
    "light" to "Lights", "switch" to "Switches and plugs", "fan" to "Fans", "lock" to "Locks", "cover" to "Doors and blinds", "climate" to "Thermostats",
    "camera" to "Cameras", "media_player" to "TVs and speakers", "scene" to "Scenes", "script" to "Scripts", "input_boolean" to "Helpers",
    "vacuum" to "Vacuums", "sensor" to "Sensors", "binary_sensor" to "Status sensors",
)

private fun androidx.compose.foundation.lazy.LazyListScope.haSection(a: MainActivity, theme: VanillaTheme) {
    heading("Home Assistant", "New lights, switches and locks show up on their own. OK shows or hides one on Home.")
    val all = a.haAll.value
    if (all.isEmpty()) { item { SetRow("Not connected", "Turn on the Home widget, or add Home Assistant in the setup app", theme) {} }; return }
    val shown = a.ha.value.map { it.id }.toSet()
    HA_DOMAINS.forEach { (domain, label) ->
        val list = all.filter { it.domain == domain }.sortedBy { it.name.lowercase() }
        if (list.isEmpty()) return@forEach
        heading(label)
        list.forEach { e -> item(e.id) { SetRow(e.name, if (e.id in shown) "Shown" else "Hidden", theme) { a.setHaShown(e.id, e.id !in shown) } } }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.systemSection(a: MainActivity, theme: VanillaTheme, onAdvanced: () -> Unit, onClose: () -> Unit) {
    val stock = HomeButtonService.stockHome(a)
    val stockName = stock?.let { runCatching { a.packageManager.getApplicationLabel(a.packageManager.getApplicationInfo(it.packageName, 0)).toString() }.getOrNull() } ?: "original home"
    heading("Rooms")
    item {
        SetRow("Show this TV to other TVs", if (a.roomsPrivate.value) "Off: private, other TVs can't see it or send it channels" else "On", theme) {
            a.setRoomsPrivate(!a.roomsPrivate.value)
        }
    }
    heading("System")
    item { SetRow("Android settings", "Wi-Fi, display, remotes", theme) { onClose(); a.openSettings() } }
    if (stock != null) item { SetRow("Open $stockName", "The box's original home screen", theme) { onClose(); HomeButtonService.openStockHome(a) } }
    item {
        var released by remember { mutableStateOf(HomeButtonService.released(a)) }
        SetRow("Home button", if (released) "Opens $stockName" else "Opens Vanilla Home", theme) { released = !released; HomeButtonService.setReleased(a, released) }
    }
    item { SetRow("Config link", "Where this box gets its settings", theme) { onClose(); onAdvanced() } }
    heading("Updates")
    item {
        val ver = { pkg: String -> Updates.installed(a, pkg)?.second ?: "not installed" }
        SetRow("Versions", "Home ${ver("tv.vanilla.launcher")} · Live TV ${ver("tv.vanilla.live")}", theme) {}
    }
    item { SetRow("Check for updates", a.updateStatus.value.ifBlank { "Get the newest Vanilla Home and Live TV" }, theme) { a.updateNow() } }
}

@Composable
private fun NavRow(label: String, selected: Boolean, theme: VanillaTheme, modifier: Modifier, onFocus: () -> Unit) {
    Surface(
        onClick = onFocus,
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp).onFocusChanged { if (it.isFocused) onFocus() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color(0x26FFFFFF) else Color.Transparent, focusedContainerColor = Color.White,
            contentColor = Color(0xCCFFFFFF), focusedContentColor = Color(0xFF111111),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) { Text(label, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
}

@Composable
private fun SetRow(label: String, value: String, theme: VanillaTheme, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x14FFFFFF), focusedContainerColor = Color.White,
            contentColor = Color.White, focusedContentColor = Color(0xFF111111),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
            Text(value, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp).widthIn(max = 230.dp).alpha(0.75f), maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}

@Composable
private fun ThemeCard(t: VanillaTheme, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        onClick = onClick,
        modifier = Modifier.size(122.dp, 72.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(if (selected) 3.dp else 1.dp, if (selected) Color.White else Color(0x33FFFFFF)), shape = shape),
            focusedBorder = Border(BorderStroke(3.dp, t.accent), shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(t.background))) {
            Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) { i -> Box(Modifier.size(if (i == 0) 40.dp else 24.dp, 24.dp).clip(themeShape(t.copy(radius = 5))).background(t.panel)) }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(10.dp).clip(CircleShape).background(t.accent))
            Text(t.label, color = t.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
        }
    }
}

/** Six landscapes at a time in the theme's colours. Moving previews one on Home, OK keeps it, Back puts the old one back. */
@Composable
private fun WallPicker(a: MainActivity, onClose: () -> Unit) {
    val orig = remember { a.look.value.wallpaper }
    var kind by remember { mutableStateOf("mix") }
    var batch by remember { mutableIntStateOf((System.currentTimeMillis() / 1000 % 100000).toInt()) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(120); runCatching { first.requestFocus() } }
    val theme = a.theme
    fun set(w: String?) = a.setLook(a.look.value.copy(wallpaper = w))
    Dialog(onDismissRequest = { set(orig); onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.End) {
            Column(Modifier.width(624.dp).fillMaxHeight().background(PANEL).padding(horizontal = 22.dp, vertical = 24.dp)) {
                Text("Wallpaper", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("Move to preview on Home. OK keeps it, Back cancels.", color = Color(0x99FFFFFF), fontSize = 11.sp)
                FlowRow(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Scenery.KINDS.forEach { (k, label) -> Chip(label, k == kind) { kind = k } }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    (0 until 6).forEach { i ->
                        val spec = Scenery.spec(kind, batch * 10 + i)
                        key(spec) { Thumb(spec, theme, spec == a.look.value.wallpaper, if (i == 0) Modifier.focusRequester(first) else Modifier, { set(spec) }) { set(spec); onClose() } }
                    }
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("More like these", false) { batch++ }
                    Chip("No wallpaper", a.look.value.wallpaper == null) { set(null); onClose() }
                }
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) = Surface(
    onClick = onClick,
    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
    colors = ClickableSurfaceDefaults.colors(
        containerColor = if (selected) Color(0x40FFFFFF) else Color(0x14FFFFFF), focusedContainerColor = Color.White,
        contentColor = Color.White, focusedContentColor = Color(0xFF111111),
    ),
    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
) { Text(label, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) }

@Composable
private fun Thumb(spec: String, t: VanillaTheme, selected: Boolean, modifier: Modifier, onFocus: () -> Unit, onClick: () -> Unit) {
    val img by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, spec, t.accent, t.background) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Scenery.render(spec, t, 384, 216)?.asImageBitmap() }
    }
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.size(184.dp, 104.dp).onFocusChanged { if (it.isFocused) onFocus() },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color(0x14FFFFFF), focusedContainerColor = Color(0x14FFFFFF)),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent), shape = shape),
            focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) { img?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) } }
}
