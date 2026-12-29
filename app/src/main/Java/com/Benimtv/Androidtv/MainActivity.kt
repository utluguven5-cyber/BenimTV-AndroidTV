package com.benimtv.androidtv

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

data class Channel(
    val id: String,
    val name: String,
    val category: String,
    val url: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFE50914),
                    background = Color(0xFF0F1014),
                    surface = Color(0xFF1A1C24)
                )
            ) {
                BenimTVApp()
            }
        }
    }
}

fun defaultChannels(): List<Channel> = listOf(
    Channel("1", "Örnek Türk Kanalı (Test)", "Türk Kanalları", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"),
    Channel("2", "Örnek Belgesel (Doğa)", "Belgeseller", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"),
    Channel("3", "Örnek Aksiyon Filmi", "Aksiyon Filmler", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"),
    Channel("4", "Örnek Dizi Bölümü", "Diziler", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"),
    Channel("5", "Örnek Yabancı Kanal", "Yabancı Kanallar", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"),
    Channel("6", "Örnek Spor Yayını", "Spor & Haber", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8")
)

fun parseM3U(content: String): List<Channel> {
    val list = mutableListOf<Channel>()
    val lines = content.lines()
    var currentName = "Bilinmeyen Kanal"
    var currentGroup = "Genel"
    var index = 1

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("#EXTINF")) {
            val groupMatch = Regex("""group-title="([^"]+)"""").find(trimmed)
            currentGroup = groupMatch?.groupValues?.get(1) ?: "Genel"
            val namePart = trimmed.substringAfterLast(",", "").trim()
            if (namePart.isNotEmpty()) currentName = namePart
        } else if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
            list.add(Channel(id = "m3u_$index", name = currentName, category = currentGroup, url = trimmed))
            index++
        }
    }
    return list
}

@Composable
fun BenimTVApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("benimtv_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var channels by remember { mutableStateOf(defaultChannels()) }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites", emptySet()) ?: emptySet()) }
    var recents by remember { mutableStateOf(prefs.getStringSet("recents", emptySet())?.toList() ?: emptyList()) }
    var selectedMenu by remember { mutableStateOf("Tümü") }
    var searchQuery by remember { mutableStateOf("") }
    var m3uUrl by remember { mutableStateOf(prefs.getString("m3u_url", "") ?: "") }
    var statusMessage by remember { mutableStateOf("") }
    var playingChannel by remember { mutableStateOf<Channel?>(null) }

    fun toggleFavorite(id: String) {
        val updated = favorites.toMutableSet()
        if (updated.contains(id)) updated.remove(id) else updated.add(id)
        favorites = updated
        prefs.edit().putStringSet("favorites", updated).apply()
    }

    fun addRecent(id: String) {
        val updated = (listOf(id) + recents.filter { it != id }).take(20)
        recents = updated
        prefs.edit().putStringSet("recents", updated.toSet()).apply()
    }

    if (playingChannel != null) {
        BackHandler { playingChannel = null }
        VideoPlayerScreen(
            channel = playingChannel!!,
            isFavorite = favorites.contains(playingChannel!!.id),
            onToggleFavorite = { toggleFavorite(playingChannel!!.id) },
            onBack = { playingChannel = null }
        )
        return
    }

    val dynamicCategories = remember(channels) {
        channels.map { it.category }.distinct()
    }

    val menuItems = remember(dynamicCategories) {
        listOf("Tümü", "Favoriler", "Son İzlenenler", "Arama", "Ayarlar") + dynamicCategories
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F1014))
    ) {
        // Sol Menü (Sidebar)
        LazyColumn(
            modifier = Modifier
                .width(240.dp)
                .fillMaxHeight()
                .background(Color(0xFF161820))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = "BenimTV",
                    color = Color(0xFFE50914),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 16.dp, start = 8.dp)
                )
            }
            items(menuItems) { item ->
                SidebarItem(
                    title = item,
                    selected = selectedMenu == item,
                    onClick = { selectedMenu = item }
                )
            }
        }

        // Sağ İçerik Alanı
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(24.dp)
        ) {
            Text(
                text = selectedMenu,
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            when (selectedMenu) {
                "Ayarlar" -> {
                    Text("M3U / M3U8 Liste Adresi:", color = Color.LightGray, fontSize = 16.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = m3uUrl,
                        onValueChange = { m3uUrl = it },
                        placeholder = { Text("https://.../liste.m3u") },
                        modifier = Modifier.fillMaxWidth(0.8f),
                        singleLine = true
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            if (m3uUrl.isNotBlank()) {
                                statusMessage = "Liste yükleniyor..."
                                scope.launch {
                                    try {
                                        val text = withContext(Dispatchers.IO) { URL(m3uUrl.trim()).readText() }
                                        val parsed = parseM3U(text)
                                        if (parsed.isNotEmpty()) {
                                            channels = parsed
                                            prefs.edit().putString("m3u_url", m3uUrl.trim()).apply()
                                            statusMessage = "${parsed.size} kanal başarıyla yüklendi!"
                                        } else {
                                            statusMessage = "Listede geçerli kanal bulunamadı."
                                        }
                                    } catch (e: Exception) {
                                        statusMessage = "Hata: Liste indirilemedi (${e.message})"
                                    }
                                }
                            }
                        }
                    ) {
                        Text("Listeyi Yükle ve Kaydet")
                    }
                    if (statusMessage.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(statusMessage, color = Color(0xFF4CAF50))
                    }
                }

                "Arama" -> {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Kanal, film veya dizi ara...") },
                        modifier = Modifier.fillMaxWidth(0.6f),
                        singleLine = true
                    )
                    Spacer(Modifier.height(16.dp))
                    val filtered = channels.filter {
                        it.name.contains(searchQuery, ignoreCase = true) ||
                        it.category.contains(searchQuery, ignoreCase = true)
                    }
                    ChannelGrid(
                        channels = filtered,
                        favorites = favorites,
                        onSelect = { ch ->
                            addRecent(ch.id)
                            playingChannel = ch
                        },
                        onToggleFav = { toggleFavorite(it.id) }
                    )
                }

                else -> {
                    val displayed = when (selectedMenu) {
                        "Tümü" -> channels
                        "Favoriler" -> channels.filter { favorites.contains(it.id) }
                        "Son İzlenenler" -> recents.mapNotNull { id -> channels.find { it.id == id } }
                        else -> channels.filter { it.category == selectedMenu }
                    }
                    if (displayed.isEmpty()) {
                        Text("Bu kategoride henüz içerik yok.", color = Color.Gray, fontSize = 18.sp)
                    } else {
                        ChannelGrid(
                            channels = displayed,
                            favorites = favorites,
                            onSelect = { ch ->
                                addRecent(ch.id)
                                playingChannel = ch
                            },
                            onToggleFav = { toggleFavorite(it.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SidebarItem(title: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val bgColor = when {
        focused -> Color(0xFFE50914)
        selected -> Color(0xFF2B2F3D)
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val icon = when (title) {
            "Tümü" -> Icons.Default.Tv
            "Favoriler" -> Icons.Default.Favorite
            "Son İzlenenler" -> Icons.Default.History
            "Arama" -> Icons.Default.Search
            "Ayarlar" -> Icons.Default.Settings
            else -> Icons.Default.Folder
        }
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            color = Color.White,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ChannelGrid(
    channels: List<Channel>,
    favorites: Set<String>,
    onSelect: (Channel) -> Unit,
    onToggleFav: (Channel) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 200.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(channels, key = { it.id }) { channel ->
            ChannelCard(
                channel = channel,
                isFav = favorites.contains(channel.id),
                onClick = { onSelect(channel) },
                onFavClick = { onToggleFav(channel) }
            )
        }
    }
}

@Composable
fun ChannelCard(
    channel: Channel,
    isFav: Boolean,
    onClick: () -> Unit,
    onFavClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .height(120.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color(0xFF2D3142) else Color(0xFF1A1C24))
            .border(
                width = if (focused) 3.dp else 1.dp,
                color = if (focused) Color(0xFFE50914) else Color(0xFF2A2D3A),
                shape = RoundedCornerShape(12.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = channel.category,
                color = Color(0xFFE50914),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onFavClick, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Favori",
                    tint = if (isFav) Color(0xFFE50914) else Color.Gray
                )
            }
        }
        Text(
            text = channel.name,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun VideoPlayerScreen(
    channel: Channel,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(channel.url)))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    player = exoPlayer
                    useController = true
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.6f))
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onBack) { Text("Geri") }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(channel.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(channel.category, color = Color.LightGray, fontSize = 14.sp)
                }
            }
            Button(onClick = onToggleFavorite) {
                Text(if (isFavorite) "Favoriden Çıkar" else "Favoriye Ekle")
            }
        }
    }
}
