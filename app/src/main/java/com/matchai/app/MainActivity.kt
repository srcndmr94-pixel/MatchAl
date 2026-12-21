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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    val id: Long,
    val home: String,
    val away: String,
    val homeScore: String,
    val awayScore: String,
    val elapsed: String,
    val league: String,
    val status: String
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
    var showSettings by remember { mutableStateOf(apiKey.isBlank()) }
    var matches by remember { mutableStateOf<List<MatchItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("Canlı verileri görmek için API anahtarını Ayarlar bölümüne ekle.") }
    var selectedTab by remember { mutableStateOf("CANLI") }
    val scope = rememberCoroutineScope()

    suspend fun loadFixtures(key: String, live: Boolean) {
        if (key.isBlank()) {
            error = "API anahtarı gerekli. Ayarlar bölümünden API-FOOTBALL anahtarını ekle."
            matches = emptyList()
            return
        }
        loading = true
        error = ""
        try {
            val result = withContext(Dispatchers.IO) {
                val client = OkHttpClient.Builder()
                    .callTimeout(20, TimeUnit.SECONDS)
                    .build()
                val endpoint = if (live) "https://v3.football.api-sports.io/fixtures?live=all"
                               else "https://v3.football.api-sports.io/fixtures?next=30"
                val request = Request.Builder().url(endpoint)
                    .addHeader("x-apisports-key", key.trim()).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("Veri sağlayıcı HTTP ${response.code}")
                    val root = JSONObject(response.body?.string().orEmpty())
                    val errors = root.optJSONObject("errors")
                    if (errors != null && errors.length() > 0) throw IllegalStateException(errors.toString())
                    val array = root.optJSONArray("response") ?: return@use emptyList<MatchItem>()
                    buildList {
                        for (i in 0 until array.length()) {
                            val item = array.getJSONObject(i)
                            val fixture = item.getJSONObject("fixture")
                            val teams = item.getJSONObject("teams")
                            val goals = item.optJSONObject("goals") ?: JSONObject()
                            val status = fixture.getJSONObject("status")
                            val league = item.optJSONObject("league")?.optString("name").orEmpty()
                            add(MatchItem(
                                id = fixture.optLong("id"),
                                home = teams.getJSONObject("home").optString("name"),
                                away = teams.getJSONObject("away").optString("name"),
                                homeScore = goals.optString("home", "-").takeUnless { it == "null" } ?: "-",
                                awayScore = goals.optString("away", "-").takeUnless { it == "null" } ?: "-",
                                elapsed = status.optString("elapsed").takeUnless { it == "null" }?.let { "$it′" } ?: status.optString("short"),
                                league = league,
                                status = status.optString("short")
                            ))
                        }
                    }
                }
            }
            matches = result
            if (result.isEmpty()) error = if (live) "Şu anda sağlayıcıdan canlı maç verisi gelmedi." else "Yaklaşan maç bulunamadı."
        } catch (e: Exception) {
            error = e.message ?: "Veriler alınamadı. API anahtarını ve internet bağlantısını kontrol et."
            matches = emptyList()
        } finally {
            loading = false
        }
    }

    LaunchedEffect(apiKey, selectedTab) {
        if (apiKey.isNotBlank()) {
            while (true) {
                loadFixtures(apiKey, selectedTab == "CANLI")
                delay(if (selectedTab == "CANLI") 30_000 else 300_000)
            }
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Bg, surface = Panel, primary = Accent,
            onBackground = Color.White, onSurface = Color.White
        )
    ) {
        Column(Modifier.fillMaxSize().background(Bg).padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("MATCH", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                    Text("AI  /  FOOTBALL INTELLIGENCE", color = Accent, fontSize = 10.sp, letterSpacing = 2.sp)
                }
                Surface(
                    modifier = Modifier.size(52.dp).clickable { showSettings = true },
                    color = Panel, shape = RoundedCornerShape(14.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Settings, contentDescription = "Ayarları aç", tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                }
                IconButton(onClick = { scope.launch { loadFixtures(apiKey, selectedTab == "CANLI") } }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Yenile", tint = Accent)
                }
            }
            Spacer(Modifier.height(22.dp))
            Text("DÜNYA FUTBOLU", color = Muted, fontSize = 11.sp, letterSpacing = 2.sp)
            Text("Maç merkezi", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("CANLI", "YAKLAŞAN").forEach { tab ->
                    val active = selectedTab == tab
                    Surface(
                        color = if (active) Accent else Panel,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).clickable { selectedTab = tab }.height(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(tab, color = if (active) Bg else Muted, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(if (selectedTab == "CANLI") Accent else Muted, RoundedCornerShape(50)))
                Spacer(Modifier.width(8.dp))
                Text(if (selectedTab == "CANLI") "CANLI KARŞILAŞMALAR" else "SIRADAKİ KARŞILAŞMALAR", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
                Spacer(Modifier.weight(1f))
                if (loading) CircularProgressIndicator(Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
            }
            Spacer(Modifier.height(10.dp))
            if (error.isNotBlank()) {
                Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("VERİ BAĞLANTISI", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(error, color = Muted, fontSize = 13.sp)
                        Spacer(Modifier.height(10.dp))
                        Text("AYARLARI AÇ  →", color = Accent, fontWeight = FontWeight.Bold, fontSize = 11.sp,
                            modifier = Modifier.clickable { showSettings = true }.padding(vertical = 8.dp))
                    }
                }
            }
            if (matches.isEmpty()) {
                Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("⚽", fontSize = 30.sp)
                        Spacer(Modifier.height(8.dp))
                        Text("Maç merkezi hazır", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("Maçlar, takım formu, oyuncu istatistikleri ve tahminler burada görüntülenecek.",
                            color = Muted, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("TAKIM FORMU", "OYUNCU ANALİZİ", "MAÇ TAHMİNİ").forEach { item ->
                        Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                            Text(item, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(matches, key = { it.id }) { match ->
                    MatchCard(match)
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("MAÇLAR", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { selectedTab = "CANLI" })
                Text("YAKLAŞAN", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { selectedTab = "YAKLAŞAN" })
                Text("AYARLAR", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { showSettings = true })
            }
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                containerColor = Panel,
                title = { Text("Veri sağlayıcı ayarı", color = Color.White) },
                text = {
                    Column {
                        Text("Gerçek maç, kadro, oyuncu ve sakatlık verileri için API-FOOTBALL anahtarı gerekir. Anahtar cihazında saklanır.", color = Muted, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            label = { Text("API anahtarı") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("api-football.com", color = Accent, fontSize = 11.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        prefs.edit().putString("api_key", apiKey.trim()).apply()
                        showSettings = false
                        scope.launch { loadFixtures(apiKey, selectedTab == "CANLI") }
                    }) { Text("KAYDET", color = Accent) }
                },
                dismissButton = {
                    TextButton(onClick = { showSettings = false }) { Text("KAPAT", color = Muted) }
                }
            )
        }
    }
}

@Composable
private fun MatchCard(match: MatchItem) {
    Surface(color = Panel, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(match.league.uppercase(), color = Muted, fontSize = 9.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Text(match.elapsed, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(match.home, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("${match.homeScore}  -  ${match.awayScore}", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black)
                Text(match.away, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
            Spacer(Modifier.height(8.dp))
            Text("Maç analizi ve tahmin modülü sonraki geliştirme aşamasında", color = Muted, fontSize = 10.sp)
        }
    }
}
