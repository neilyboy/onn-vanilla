package tv.vanilla.launcher

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Layouts besides Minimal and Widgets: "cinema", "ambient" and "spotlight". */
val LAYOUTS = linkedMapOf(
    "minimal" to "Minimal (clock and apps)",
    "grid" to "Widgets",
    "cinema" to "Cinema (artwork and poster rows)",
    "ambient" to "Ambient (art, widgets fade away)",
    "spotlight" to "Spotlight (big clock, one card)",
)

/** What the Cinema backdrop and title area show for the focused poster, channel or game. */
data class Hero(val title: String, val sub: String, val art: String = "", val logos: List<String> = emptyList(), val tag: String = "", val progress: Float = -1f, val colors: List<Color> = emptyList())

private val gameTime = DateTimeFormatter.ofPattern("EEE h:mm a")
private fun GGame.whenText() = if (state == "pre" && start > 0) Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).format(gameTime) else detail
private fun GGame.hero(theme: VanillaTheme) = Hero(
    "${away.name.ifBlank { away.abbr }} at ${home.name.ifBlank { home.abbr }}",
    listOf(if (state == "pre") "" else "${away.abbr} ${away.score} · ${home.abbr} ${home.score}", whenText(), network).filter { it.isNotBlank() }.joinToString("  ·  "),
    logos = listOf(away.logo, home.logo).filter { it.isNotBlank() }, tag = if (state == "in") "LIVE · $league" else league,
    colors = listOf(teamColor(away.color, theme.accent), teamColor(home.color, theme.accent)),
)

/** Today's games: live first, then your teams, then by start time; finished games last. */
fun slate(g: LiveGlance?) = g?.games.orEmpty().sortedWith(compareBy({ if (it.state == "in") 0 else if (it.state == "pre") 1 else 2 }, { !it.fav }, { it.start }))

@Composable
fun CinemaBackdrop(hero: Hero?, theme: VanillaTheme) {
    val base = theme.background.first()
    Crossfade(hero, animationSpec = tween(700), label = "backdrop") { h ->
        Box(Modifier.fillMaxSize()) {
            when {
                h == null -> {}
                h.art.isNotBlank() -> AsyncImage(h.art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(18.dp).alpha(0.7f))
                h.colors.size >= 2 -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(h.colors[0].copy(alpha = 0.55f), base, h.colors[1].copy(alpha = 0.55f)))))
                else -> Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(theme.accent.copy(alpha = 0.25f), Color.Transparent), radius = 1400f)))
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to base.copy(alpha = 0.95f), 0.55f to base.copy(alpha = 0.55f), 1f to Color.Transparent)))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to base)))
}

@Composable
fun CinemaHome(a: MainActivity, theme: VanillaTheme, hero: Hero?, onHero: (Hero) -> Unit, modifier: Modifier) {
    val g = a.glance.value
    val ctx = LocalContext.current
    val games = slate(g).take(12)
    LaunchedEffect(g == null) {
        if (hero == null) (games.firstOrNull()?.hero(theme) ?: g?.resume?.firstOrNull()?.let { Hero(it.title, it.subtitle, it.poster, progress = it.progress) })?.let(onHero)
    }
    Column(modifier) {
        Column(Modifier.height(130.dp), verticalArrangement = Arrangement.Bottom) {
            hero?.let { h ->
                if (h.tag.isNotBlank()) Text(h.tag.uppercase(), color = theme.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    h.logos.forEach { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.padding(end = 10.dp).size(44.dp)) }
                    Text(h.title, color = theme.text, fontSize = 34.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (h.sub.isNotBlank()) Text(h.sub, color = theme.subText, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp).fillMaxWidth(0.6f))
                if (h.progress > 0f) Progress(h.progress, theme, Modifier.padding(top = 8.dp).width(260.dp))
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (games.isNotEmpty()) item { Shelf("Today's games", theme) {
                items(games, key = { it.id }) { gm ->
                    HeroCard(theme, 210.dp, 112.dp, gm.hero(theme), onHero, { openLive(ctx, "tune", "game:" + gm.home.abbr) }) {
                        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            listOf(gm.away, gm.home).forEach { t ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (t.logo.isNotBlank()) AsyncImage(t.logo, null, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(t.abbr, color = theme.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    if (gm.state != "pre") Text(t.score, color = theme.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (gm.state == "in") Box(Modifier.padding(end = 5.dp).size(6.dp).clip(CircleShape).background(Color(0xFFE53935)))
                                Text(listOf(gm.whenText(), gm.network).filter { it.isNotBlank() }.joinToString(" · "), color = theme.subText, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            } }
            g?.resume?.takeIf { it.isNotEmpty() }?.let { list -> item { Shelf("Continue watching", theme) {
                items(list, key = { it.key }) { r -> PosterCard(r.title, r.poster, r.progress, theme, Hero(r.title, r.subtitle, r.poster, tag = "Continue watching", progress = r.progress), onHero) { openLive(ctx, "vod_key", r.key) } }
            } } }
            g?.onNow?.takeIf { it.isNotEmpty() }?.let { list -> item { Shelf("On now", theme) {
                items(list, key = { it.name }) { c ->
                    HeroCard(theme, 230.dp, 74.dp, Hero(c.title.ifBlank { c.name }, "${c.name} · on now", logos = listOf(c.logo).filter { it.isNotBlank() }, tag = "Live TV", progress = c.progress), onHero, { openLive(ctx, "tune", c.name) }) {
                        Row(Modifier.fillMaxSize().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (c.logo.isNotBlank()) AsyncImage(c.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.size(44.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, color = theme.subText, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(c.title.ifBlank { "Live" }, color = theme.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            } } }
            g?.newVod?.takeIf { it.isNotEmpty() }?.let { list -> item { Shelf("New movies & shows", theme) {
                items(list, key = { it.id }) { v -> PosterCard(v.title, v.poster, -1f, theme, Hero(v.title, if (v.series) "Series" else "Movie", v.poster, tag = "New on Movies & Series"), onHero) { openLive(ctx, "vod_id", (if (v.series) "s:" else "m:") + v.id) } }
            } } }
        }
    }
}

@Composable
private fun Shelf(title: String, theme: VanillaTheme, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column {
        Text(title, color = theme.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp), content = content)
    }
}

@Composable
private fun HeroCard(theme: VanillaTheme, w: Dp, h: Dp, hero: Hero, onHero: (Hero) -> Unit, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = tileColors(theme),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(androidx.compose.foundation.BorderStroke(2.dp, theme.accent))),
        modifier = Modifier.size(w, h).onFocusChanged { if (it.isFocused) onHero(hero) },
    ) { Box(Modifier.fillMaxSize(), content = content) }
}

@Composable
private fun PosterCard(title: String, poster: String, progress: Float, theme: VanillaTheme, hero: Hero, onHero: (Hero) -> Unit, onClick: () -> Unit) {
    HeroCard(theme, 112.dp, 164.dp, hero, onHero, onClick) {
        if (poster.isNotBlank()) AsyncImage(poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Text(title, color = theme.text, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
        if (progress >= 0f) Progress(progress, theme, Modifier.align(Alignment.BottomCenter).padding(6.dp))
    }
}

@Composable
private fun BigClock(cfg: LauncherConfig, theme: VanillaTheme, weather: Weather?, size: Int) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(1000L - System.currentTimeMillis() % 1000L) } }
    val timeFmt = remember(cfg.clock24h) { DateTimeFormatter.ofPattern(if (cfg.clock24h) "HH:mm" else "h:mm") }
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(now.format(timeFmt), color = theme.text, fontSize = size.sp, fontWeight = FontWeight.Thin, lineHeight = size.sp)
            if (!cfg.clock24h) Text(if (now.hour < 12) " AM" else " PM", color = theme.subText, fontSize = (size / 5).sp, modifier = Modifier.padding(bottom = (size / 6).dp))
        }
        Text(now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), color = theme.subText, fontSize = (size / 5).sp)
        if (cfg.hasWeather && weather != null) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(weatherIcon(weather.codeNow, weather.isDay), null, tint = theme.text, modifier = Modifier.size((size / 4).dp))
            Spacer(Modifier.width(10.dp))
            Text("${weather.tempNow}${if (cfg.fahrenheit) "°" else "°C"}  ${weatherLabel(weather.codeNow)}", color = theme.text, fontSize = (size / 5).sp)
            weather.days.firstOrNull()?.let { Text("   ${it.high}° / ${it.low}°", color = theme.subText, fontSize = (size / 6).sp) }
        }
    }
}

/** Ambient: art fills the screen; the dock and cards fade out after 10 s without a key press and come back on the next one. */
@Composable
fun AmbientHome(a: MainActivity, cfg: LauncherConfig, theme: VanillaTheme, onZoom: (String) -> Unit, dock: @Composable () -> Unit, modifier: Modifier) {
    var shown by remember { mutableStateOf(true) }
    val last = a.lastInput.longValue
    LaunchedEffect(last) { shown = true; delay(10_000); shown = false }
    val fade by animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) 250 else 1500), label = "ambient")
    Column(modifier.onPreviewKeyEvent { !shown && it.key != Key.Back }) {
        Spacer(Modifier.weight(1f))
        Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent))).padding(horizontal = 20.dp, vertical = 14.dp)) {
            BigClock(cfg, theme, a.weather.value, 84)
        }
        Column(Modifier.alpha(fade)) {
            val next = slate(a.glance.value).firstOrNull { it.state != "post" }
            val lead = a.news.value.firstOrNull()
            if (next != null || lead != null) Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                next?.let { gm -> GlassChip(theme, onClick = { openLive(a, "tune", "game:" + gm.home.abbr) }) {
                    listOf(gm.away.logo, gm.home.logo).filter { it.isNotBlank() }.forEach { AsyncImage(it, null, modifier = Modifier.padding(end = 6.dp).size(22.dp)) }
                    Text("${gm.away.abbr} at ${gm.home.abbr} · ${if (gm.state == "in") "${gm.away.score}-${gm.home.score} " + gm.detail else gm.whenText()}${if (gm.network.isNotBlank()) " · " + gm.network else ""}", color = theme.text, fontSize = 13.sp, maxLines = 1)
                } }
                lead?.let { h -> GlassChip(theme, Modifier.widthIn(max = 460.dp), onClick = { a.newsLead.value = h; onZoom("news") }) {
                    Text(h.source.uppercase(), color = theme.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text(h.title, color = theme.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } }
            }
            Spacer(Modifier.height(18.dp))
            dock()
        }
    }
}

@Composable
private fun GlassChip(theme: VanillaTheme, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Black.copy(alpha = 0.45f), focusedContainerColor = theme.tileFocused),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(androidx.compose.foundation.BorderStroke(2.dp, theme.accent))),
        modifier = modifier,
    ) { Row(Modifier.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, content = content) }
}

/** Spotlight: a big clock and one large card that cycles through the next game, the top headline and the forecast. */
@Composable
fun SpotlightHome(a: MainActivity, cfg: LauncherConfig, theme: VanillaTheme, onZoom: (String) -> Unit, modifier: Modifier) {
    val games = slate(a.glance.value).filter { it.state != "post" }.take(3)
    val news = a.news.value.filter { it.image.isNotBlank() }.take(2).ifEmpty { a.news.value.take(2) }
    val w = a.weather.value
    val slides: List<String> = games.indices.map { "g$it" } + news.indices.map { "n$it" } + listOfNotNull(if (cfg.hasWeather && w != null) "w" else null)
    var index by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(slides.size, focused) { while (!focused && slides.isNotEmpty()) { delay(8000); index = (index + 1) % slides.size } }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { BigClock(cfg, theme, w, 128) }
        if (slides.isEmpty()) return@Row
        val slide = slides[index % slides.size]
        Surface(
            onClick = { when (slide[0]) { 'g' -> openLive(a, "tune", "game:" + games[slide.drop(1).toInt()].home.abbr); 'n' -> { a.newsLead.value = news[slide.drop(1).toInt()]; onZoom("news") }; else -> onZoom("weather") } },
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(22.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = theme.panel, focusedContainerColor = theme.panel),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
            border = ClickableSurfaceDefaults.border(border = Border(androidx.compose.foundation.BorderStroke(1.dp, theme.edge)), focusedBorder = Border(androidx.compose.foundation.BorderStroke(2.dp, theme.accent))),
            modifier = Modifier.size(560.dp, 315.dp).onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) { Key.DirectionRight -> { index = (index + 1) % slides.size; true }; Key.DirectionLeft -> { index = (index - 1 + slides.size) % slides.size; true }; else -> false }
                },
        ) {
            Crossfade(slide, animationSpec = tween(600), label = "spot") { s ->
                Box(Modifier.fillMaxSize()) {
                    when (s[0]) {
                        'g' -> { val gm = games[s.drop(1).toInt()]; val h = gm.hero(theme)
                            Box(Modifier.fillMaxSize().background(Brush.linearGradient(h.colors.map { it.copy(alpha = 0.6f) } + theme.background.first())))
                            Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                Text(h.tag.uppercase(), color = theme.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                                    listOf(gm.away, gm.home).forEachIndexed { i, t ->
                                        if (i == 1) Text(if (gm.state == "pre") "at" else "–", color = theme.subText, fontSize = 22.sp)
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            if (t.logo.isNotBlank()) AsyncImage(t.logo, null, modifier = Modifier.size(84.dp))
                                            Text(if (gm.state == "pre") t.abbr else "${t.abbr}  ${t.score}", color = theme.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                Text(listOf(gm.whenText(), gm.network).filter { it.isNotBlank() }.joinToString("  ·  "), color = theme.text, fontSize = 15.sp)
                            }
                        }
                        'n' -> { val h = news[s.drop(1).toInt()]
                            if (h.image.isNotBlank()) AsyncImage(h.image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))))
                            Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                                Text(h.source.uppercase(), color = theme.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Text(h.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        else -> if (w != null) Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Text("FORECAST", color = theme.subText, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                w.days.take(5).forEach { d ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(d.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()).uppercase(), color = theme.subText, fontSize = 13.sp)
                                        Icon(weatherIcon(d.code, true), null, tint = theme.text, modifier = Modifier.padding(vertical = 8.dp).size(38.dp))
                                        Text("${d.high}°", color = theme.text, fontSize = 20.sp)
                                        Text("${d.low}°", color = theme.subText, fontSize = 15.sp)
                                    }
                                }
                            }
                            Text(cfg.locationName, color = theme.subText, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}
