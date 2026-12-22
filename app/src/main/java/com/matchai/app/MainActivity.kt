package com.matchai.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val Bg = Color(0xFF080D18)
private val Panel = Color(0xFF111A2B)
private val Accent = Color(0xFF42D6A4)
private val Muted = Color(0xFF91A0B8)

data class MatchItem(
    val id: Long, val home: String, val away: String,
    val homeScore: String, val awayScore: String,
    val elapsed: String, val league: String, val status: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MatchAIApp(this) }
    }
}

@Composable
private fun MatchAIApp(context: Context) {
    val prefs = remember { context.getSharedPreferences("matchai", Context.MODE_PRIVATE) }
    var apiKey by remember { mutableStateOf(prefs.getString("api_key", "") ?: "") }
    var keyInput by remember { mutableStateOf(apiKey) }
    var showSettings by remember { mutableStateOf(apiKey.isBlank()) }
    var matches by remember { mutableStateOf<List<MatchItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("Maçları yüklemek için API anahtarını kaydet.") }
    var selectedTab by remember { mutableStateOf("YAKLAŞAN") }
    var refreshToken by remember { mutableIntStateOf(0) }
    var lastUpdated by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun loadFixtures(key: String, live: Boolean) {
        if (key.isBlank()) {
            matches = emptyList()
            error = "API anahtarı kayıtlı değil. Ayarlar bölümünden anahtarını ekle."
            return
        }
        loading = true
        error = ""
        try {
            val result = withContext(Dispatchers.IO) {
                val client = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(20, TimeUnit.SECONDS)
                    .callTimeout(25, TimeUnit.SECONDS)
                    .build()
                val endpoint = if (live)
                    "https://v3.football.api-sports.io/fixtures?live=all"
                else
                    "https://v3.football.api-sports.io/fixtures?from=" + java.time.LocalDate.now().toString() + "&to=" + java.time.LocalDate.now().plusDays(7).toString() + "&timezone=Europe%2FIstanbul"
                val request = Request.Builder().url(endpoint)
                    .header("x-apisports-key", key.trim())
                    .header("Accept", "application/json")
                    .build()
                client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    val root = try { JSONObject(body) } catch (_: Exception) {
                        throw IllegalStateException("Sağlayıcı geçerli JSON döndürmedi (HTTP ${response.code}).")
                    }
                    val apiErrors = root.optJSONObject("errors")
                    if (!response.isSuccessful) {
                        val detail = apiErrors?.toString()?.takeIf { it != "{}" }
                            ?: root.optString("message").takeIf { it.isNotBlank() }
                            ?: body.take(240).ifBlank { "Açıklama gönderilmedi." }
                        throw IllegalStateException("HTTP ${response.code}: $detail")
                    }
                    if (apiErrors != null && apiErrors.length() > 0) {
                        throw IllegalStateException("API hatası: ${apiErrors}")
                    }
                    val responseArray = root.optJSONArray("response")
                        ?: throw IllegalStateException("API yanıtında maç listesi bulunamadı.")
                    buildList {
                        for (i in 0 until responseArray.length()) {
                            val item = responseArray.optJSONObject(i) ?: continue
                            val fixture = item.optJSONObject("fixture") ?: continue
                            val teams = item.optJSONObject("teams") ?: continue
                            val home = teams.optJSONObject("home")?.optString("name").orEmpty()
                            val away = teams.optJSONObject("away")?.optString("name").orEmpty()
                            if (home.isBlank() || away.isBlank()) continue
                            val goals = item.optJSONObject("goals") ?: JSONObject()
                            val status = fixture.optJSONObject("status") ?: JSONObject()
                            val elapsedValue = status.optString("elapsed").takeUnless { it == "null" || it.isBlank() }
                            add(MatchItem(
                                id = fixture.optLong("id", i.toLong()),
                                home = home,
                                away = away,
                                homeScore = goals.optString("home", "-").takeUnless { it == "null" } ?: "-",
                                awayScore = goals.optString("away", "-").takeUnless { it == "null" } ?: "-",
                                elapsed = elapsedValue?.let { "${it}′" } ?: status.optString("short", ""),
                                league = item.optJSONObject("league")?.optString("name").orEmpty(),
                                status = status.optString("short")
                            ))
                        }
                    }
                }
            }
            matches = result
            lastUpdated = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
            error = if (result.isEmpty()) {
                if (live) "API bağlantısı başarılı; şu anda canlı maç bulunmuyor. Yaklaşan sekmesine geç."
                else "API bağlantısı başarılı ancak sağlayıcı yaklaşan maç döndürmedi."
            } else ""
        } catch (e: Exception) {
            matches = emptyList()
            error = e.message ?: "Bağlantı kurulamadı. İnternetini ve API anahtarını kontrol et."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(apiKey, selectedTab, refreshToken) {
        if (apiKey.isNotBlank() && !showSettings) {
            loadFixtures(apiKey, selectedTab == "CANLI")
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Panel, primary = Accent,
        onBackground = Color.White, onSurface = Color.White
    )) {
        if (showSettings) {
            Column(
                Modifier.fillMaxSize().background(Bg).statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showSettings = false }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Geri", tint = Color.White)
                    }
                    Text("VERİ BAĞLANTISI", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(24.dp))
                Text("API-FOOTBALL", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.height(8.dp))
                Text("Maç verilerini yüklemek için API anahtarını cihazına kaydet.", color = Muted, fontSize = 14.sp)
                Spacer(Modifier.height(20.dp))
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("API anahtarı") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent, focusedLabelColor = Accent,
                        unfocusedBorderColor = Muted, focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        val cleanKey = keyInput.trim()
                        if (cleanKey.isBlank()) {
                            error = "API anahtarı boş. Önce anahtarı gir."
                        } else {
                            prefs.edit().putString("api_key", cleanKey).apply()
                            apiKey = cleanKey
                            showSettings = false
                            selectedTab = "YAKLAŞAN"
                            refreshToken++
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("KAYDET VE BAĞLAN", color = Bg, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        prefs.edit().remove("api_key").apply()
                        apiKey = ""
                        keyInput = ""
                        matches = emptyList()
                        error = "API anahtarı cihazdan silindi."
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("KAYITLI ANAHTARI SİL", color = Muted) }
                Spacer(Modifier.height(16.dp))
                Text("Anahtar yalnızca bu cihazda saklanır. Sohbet veya günlük kayıtlarına yazılmaz.", color = Muted, fontSize = 11.sp)
            }
        } else {
            Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding().padding(horizontal = 18.dp)) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("MATCHAI", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        Text("FOOTBALL INTELLIGENCE", color = Accent, fontSize = 10.sp, letterSpacing = 2.sp)
                    }
                    IconButton(onClick = { showSettings = true; keyInput = apiKey }) {
                        Icon(Icons.Default.Settings, contentDescription = "Ayarlar", tint = Color.White)
                    }
                    IconButton(onClick = { refreshToken++ }, enabled = !loading) {
                        Icon(Icons.Default.Refresh, contentDescription = "Yenile", tint = Accent)
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text("DÜNYA FUTBOLU", color = Muted, fontSize = 11.sp, letterSpacing = 2.sp)
                Text("Maç merkezi", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("CANLI", "YAKLAŞAN").forEach { tab ->
                        val active = selectedTab == tab
                        Surface(
                            color = if (active) Accent else Panel,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(46.dp).clickable { selectedTab = tab }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(tab, color = if (active) Bg else Muted, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (selectedTab == "CANLI") "CANLI KARŞILAŞMALAR" else "YAKLAŞAN KARŞILAŞMALAR",
                        color = Muted, fontSize = 10.sp, letterSpacing = 1.3.sp, modifier = Modifier.weight(1f))
                    if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = Accent, strokeWidth = 2.dp)
                    else if (lastUpdated.isNotBlank()) Text("Güncelleme $lastUpdated", color = Muted, fontSize = 10.sp)
                }
                Spacer(Modifier.height(10.dp))
                if (error.isNotBlank()) {
                    Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(15.dp)) {
                            Text(if (matches.isEmpty()) "MAÇ VERİSİ / BAĞLANTI DURUMU" else "BİLGİ",
                                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(error, color = Muted, fontSize = 13.sp)
                            if (apiKey.isBlank()) {
                                TextButton(onClick = { keyInput = ""; showSettings = true }) {
                                    Text("API ANAHTARI EKLE", color = Accent)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                if (matches.isEmpty() && loading) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Accent)
                    }
                } else if (matches.isEmpty()) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text("Gerçek maç verisi geldiğinde karşılaşmalar burada listelenecek.",
                            color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 18.dp)
                    ) {
                        items(matches, key = { it.id }) { MatchCard(it) }
                    }
                }
                Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("MAÇLAR", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { selectedTab = "CANLI" })
                    Text("YAKLAŞAN", color = if (selectedTab == "YAKLAŞAN") Accent else Muted,
                        fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { selectedTab = "YAKLAŞAN" })
                    Text("AYARLAR", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { keyInput = apiKey; showSettings = true })
                }
            }
        }
    }
}

@Composable
private fun MatchCard(match: MatchItem) {
    Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(match.league.uppercase(), color = Muted, fontSize = 9.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Text(match.elapsed, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(match.home, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f), maxLines = 2)
                Text("${match.homeScore} - ${match.awayScore}", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black)
                Text(match.away, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 2)
            }
        }
    }
}
