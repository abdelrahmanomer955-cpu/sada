@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
package com.sada.app

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

private val Bg = Color(0xFF0B0F10)
private val CardBg = Color(0xFF141A1C)
private val Border = Color(0xFF223033)
private val Teal = Color(0xFF2DD4BF)
private val Red = Color(0xFFEF4444)
private val TextMain = Color(0xFFE6F0EF)
private val Muted = Color(0xFF8CA0A0)
private val latin = Locale.forLanguageTag("ar-u-nu-latn")

private fun fmtDur(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

private fun fmtTime(t: Long): String = SimpleDateFormat("h:mm a", latin).format(Date(t))
private fun dayKey(t: Long): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(t))

private fun dayLabel(t: Long): String {
    val now = System.currentTimeMillis()
    return when (dayKey(t)) {
        dayKey(now) -> "اليوم"
        dayKey(now - 86_400_000L) -> "أمس"
        else -> SimpleDateFormat("d MMMM yyyy", latin).format(Date(t))
    }
}

@Composable
fun SadaApp(onToggleRecord: () -> Unit) {
    val scheme = darkColorScheme(
        primary = Teal,
        background = Bg,
        surface = CardBg,
        onSurface = TextMain,
        onBackground = TextMain,
        onPrimary = Color.Black
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            var tab by rememberSaveable { mutableIntStateOf(0) }
            val rs by RecorderService.state.collectAsState()
            Scaffold(
                containerColor = Bg,
                floatingActionButtonPosition = FabPosition.End,
                floatingActionButton = {
                    FloatingActionButton(
                        onClick = onToggleRecord,
                        shape = CircleShape,
                        containerColor = if (rs.recording) Red else Teal,
                        contentColor = Color.Black
                    ) {
                        Icon(if (rs.recording) Icons.Filled.Stop else Icons.Filled.Mic, "تسجيل")
                    }
                },
                bottomBar = {
                    NavigationBar(containerColor = CardBg) {
                        listOf(
                            "التسجيلات" to Icons.Filled.GraphicEq,
                            "لوحة التحكم" to Icons.Filled.Dashboard,
                            "الملاحظات والنسخ" to Icons.Filled.EditNote,
                            "الإعدادات" to Icons.Filled.Settings
                        ).forEachIndexed { i, (label, icon) ->
                            NavigationBarItem(
                                selected = tab == i,
                                onClick = { tab = i },
                                icon = { Icon(icon, label) },
                                label = { Text(label, fontSize = 10.sp, maxLines = 1, softWrap = false) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color.Black,
                                    indicatorColor = Teal,
                                    selectedTextColor = Teal,
                                    unselectedIconColor = Muted,
                                    unselectedTextColor = Muted
                                )
                            )
                        }
                    }
                }
            ) { pad ->
                Box(Modifier.padding(pad).fillMaxSize()) {
                    when (tab) {
                        0 -> HomeScreen(onToggleRecord)
                        1 -> DashboardScreen()
                        2 -> NotesScreen()
                        else -> SettingsScreen()
                    }
                }
            }
        }
    }
}

@Composable
fun HomeScreen(onToggleRecord: () -> Unit) {
    val items by Repo.items.collectAsState()
    val rs by RecorderService.state.collectAsState()
    val notice by RecorderService.notice.collectAsState()
    val playing by Player.playing.collectAsState()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("ALL") }
    var editing by remember { mutableStateOf<Rec?>(null) }

    val shown = items.filter {
        (query.isBlank() || it.name.contains(query, true) || it.note.contains(query, true)) &&
            when (filter) {
                "CALL" -> it.type == "CALL"
                "MIC" -> it.type == "MIC"
                "SILENT" -> it.silent
                else -> true
            }
    }
    val groups = shown.groupBy { dayKey(it.createdAt) }
    val ctx = LocalContext.current
    val tick by Env.tick.collectAsState()
    val a11yOn = remember(tick) { Env.a11yEnabled(ctx) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 90.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("صدى", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = TextMain)
                    Text("${items.size} تسجيل في مكتبتك", color = Muted, fontSize = 13.sp)
                }
                IconButton({ searching = !searching; if (!searching) query = "" }) {
                    Icon(Icons.Filled.Search, "بحث", tint = TextMain)
                }
                IconButton({ filtering = !filtering }) {
                    Icon(Icons.Filled.FilterList, "فلترة", tint = if (filter != "ALL") Teal else TextMain)
                }
                IconButton(onToggleRecord) {
                    Icon(Icons.Filled.Mic, "تسجيل", tint = Teal)
                }
            }
        }
        if (searching) item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("ابحث في التسجيلات والملاحظات") }
            )
        }
        if (filtering) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL" to "الكل", "CALL" to "مكالمات", "MIC" to "ميكروفون", "SILENT" to "صامتة").forEach { (k, l) ->
                    FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(l) })
                }
            }
        }
        if (!a11yOn) item { A11yBanner() }
        if (rs.recording) item { RecordingBanner(rs) }
        notice?.let { n ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF2A1416)), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Text(n, color = TextMain, fontSize = 13.sp)
                        TextButton({ RecorderService.notice.value = null }) { Text("حسناً", color = Teal) }
                    }
                }
            }
        }
        if (shown.isEmpty()) item {
            Text(
                "لا توجد تسجيلات بعد. اضغط زر الميكروفون للبدء أو استورد ملفاتك من الإعدادات.",
                color = Muted,
                modifier = Modifier.padding(vertical = 40.dp)
            )
        }
        groups.forEach { (_, list) ->
            item(key = "h" + dayKey(list.first().createdAt)) {
                Text(
                    "${dayLabel(list.first().createdAt)} • ${list.size} تسجيل",
                    color = Muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            items(list, key = { it.id }) { r ->
                RecCard(
                    r = r,
                    playing = playing == r.id,
                    onPlay = { Player.toggle(r) },
                    onLong = { editing = r }
                )
            }
        }
    }
    editing?.let { EditDialog(it) { editing = null } }
}

@Composable
fun A11yBanner() {
    val ctx = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Teal)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("خدمة إمكانية الوصول غير مفعّلة", color = TextMain, fontWeight = FontWeight.Bold)
            Text(
                "على أجهزة Realme يُنصح بتفعيل خدمة إمكانية الوصول وضبط البطارية لتسجيل المكالمات بسلاسة.",
                color = Muted,
                fontSize = 12.sp
            )
            Button({ Env.openAccessibility(ctx) }, colors = ButtonDefaults.buttonColors(containerColor = Teal)) {
                Text("تفعيل الآن", color = Color.Black)
            }
        }
    }
}

@Composable
fun RecordingBanner(rs: RecState) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Red)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Red))
                Text("جارٍ التسجيل  ${fmtDur(rs.elapsedMs)}", color = TextMain, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(rs.source, color = Muted, fontSize = 11.sp, maxLines = 1, softWrap = false)
            }
            LinearProgressIndicator(
                progress = { rs.level },
                modifier = Modifier.fillMaxWidth(),
                color = Teal,
                trackColor = Border
            )
            if (rs.inCall) {
                Text(
                    "مكالمة نشطة: يعتمد التقاط الصوت على إعدادات النظام والجهاز (${rs.source}).",
                    color = Muted,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
fun LosslessBadge() {
    Text(
        text = "LOSSLESS",
        color = Teal,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .border(1.dp, Teal, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
fun RecCard(r: Rec, playing: Boolean, onPlay: () -> Unit, onLong: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardBg)
            .border(1.dp, Border, RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onPlay, onLongClick = onLong)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Border),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (r.type == "CALL") Icons.Filled.Call else Icons.Filled.Mic,
                contentDescription = null,
                tint = Teal,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = r.name,
                    color = TextMain,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (r.silent) {
                    Text(
                        text = "صامت",
                        color = Red,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .background(Red.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LosslessBadge()
                Text(
                    text = fmtDur(r.durationMs),
                    color = Muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false
                )
                Box(
                    Modifier.size(4.dp).clip(CircleShape)
                        .background(if (r.silent) Red else Teal)
                )
                Text(
                    text = fmtTime(r.createdAt),
                    color = Muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Teal)
                .clickable(onClick = onPlay),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = "تشغيل",
                tint = Color.Black
            )
        }
    }
}

@Composable
fun EditDialog(r: Rec, onClose: () -> Unit) {
    var name by remember { mutableStateOf(r.name) }
    var note by remember { mutableStateOf(r.note) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = CardBg,
        title = { Text("تفاصيل التسجيل") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("الاسم") }, singleLine = true)
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("ملاحظة / نص") }, minLines = 3)
                if (r.audioSourceUsed.isNotBlank()) {
                    Text("مصدر الصوت: ${r.audioSourceUsed}", color = Muted, fontSize = 11.sp)
                }
                if (r.silent) {
                    Text("هذا التسجيل صامت؛ يمكنك إضافة ملاحظة نصية لتوثيق تفاصيل المكالمة.", color = Muted, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton({
                Repo.update(r.copy(name = name.ifBlank { r.name }, note = note))
                onClose()
            }) { Text("حفظ", color = Teal) }
        },
        dismissButton = {
            Row {
                TextButton({
                    Player.stop()
                    Repo.delete(r)
                    onClose()
                }) { Text("حذف", color = Red) }
                TextButton(onClose) { Text("إلغاء") }
            }
        }
    )
}

@Composable
fun DashboardScreen() {
    val items by Repo.items.collectAsState()
    val total = items.sumOf { it.durationMs }
    val stats = listOf(
        "إجمالي التسجيلات" to "${items.size}",
        "مكالمات" to "${items.count { it.type == "CALL" }}",
        "صامتة" to "${items.count { it.silent }}",
        "إجمالي المدة" to "${total / 3_600_000}س ${(total / 60_000) % 60}د"
    )
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("لوحة التحكم", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextMain)
        stats.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (l, v) ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(CardBg)
                            .border(1.dp, Border, RoundedCornerShape(16.dp)).padding(16.dp)
                    ) {
                        Text(
                            text = v,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (l == "صامتة" && v != "0") Red else Teal
                        )
                        Text(text = l, color = Muted, fontSize = 13.sp)
                    }
                }
            }
        }
        Text("آخر التسجيلات", color = Muted, modifier = Modifier.padding(top = 8.dp))
        items.take(5).forEach {
            Text("• ${it.name}  (${fmtDur(it.durationMs)})", color = TextMain, fontSize = 14.sp)
        }
    }
}

@Composable
fun NotesScreen() {
    val items by Repo.items.collectAsState()
    var editing by remember { mutableStateOf<Rec?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("الملاحظات والنسخ", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextMain) }
        item { Text("اضغط على أي تسجيل لإضافة ملاحظة أو نص مرتبط به.", color = Muted, fontSize = 13.sp) }
        items(items.sortedByDescending { it.note.isNotBlank() }, key = { it.id }) { r ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardBg)
                    .border(1.dp, Border, RoundedCornerShape(14.dp)).clickable { editing = r }.padding(14.dp)
            ) {
                Text(r.name, color = TextMain, fontWeight = FontWeight.SemiBold)
                Text(
                    text = r.note.ifBlank { "لا توجد ملاحظة" },
                    color = if (r.note.isBlank()) Muted else TextMain,
                    fontSize = 13.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    editing?.let { EditDialog(it) { editing = null } }
}

@Composable
fun StatusRow(label: String, ok: Boolean, okText: String, badText: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (ok) Teal else Red))
        Text(label, color = TextMain, modifier = Modifier.weight(1f))
        Text(
            text = if (ok) okText else badText,
            color = if (ok) Teal else Red,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun SettingsScreen() {
    val ctx: Context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tick by Env.tick.collectAsState()
    val a11yOn = remember(tick) { Env.a11yEnabled(ctx) }
    val battOk = remember(tick) { Env.batteryIgnored(ctx) }
    val permsOk = remember(tick) {
        Env.hasPerm(ctx, android.Manifest.permission.RECORD_AUDIO) &&
            Env.hasPerm(ctx, android.Manifest.permission.READ_PHONE_STATE)
    }
    var source by remember { mutableStateOf(Settings.source) }
    var fallback by remember { mutableStateOf(Settings.autoFallback) }
    var autoCall by remember { mutableStateOf(Settings.autoRecordCalls) }
    var sr by remember { mutableIntStateOf(Settings.sampleRate) }
    val progress by Importer.progress.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { Importer.import(ctx, uris) }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        Env.tick.value++
    }

    @Composable
    fun Section(t: String) = Text(t, color = Teal, modifier = Modifier.padding(top = 16.dp), fontWeight = FontWeight.Bold)

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Text("الإعدادات", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextMain) }

        item { Section("تسجيل المكالمات") }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardBg)
                    .border(1.dp, Border, RoundedCornerShape(14.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatusRow("خدمة إمكانية الوصول", a11yOn, "مفعّلة", "غير مفعّلة")
                StatusRow("أذونات الميكروفون والهاتف", permsOk, "ممنوحة", "ناقصة")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ Env.openAccessibility(ctx) }, colors = ButtonDefaults.buttonColors(containerColor = Teal)) {
                        Text("إمكانية الوصول", fontSize = 12.sp, color = Color.Black)
                    }
                    OutlinedButton({
                        val p = mutableListOf(
                            android.Manifest.permission.RECORD_AUDIO,
                            android.Manifest.permission.READ_PHONE_STATE
                        )
                        if (android.os.Build.VERSION.SDK_INT >= 33) p += android.Manifest.permission.POST_NOTIFICATIONS
                        permLauncher.launch(p.toTypedArray())
                    }) { Text("منح الأذونات", fontSize = 12.sp) }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("تسجيل المكالمات تلقائياً", color = TextMain, modifier = Modifier.weight(1f))
                Switch(checked = autoCall, onCheckedChange = { autoCall = it; Settings.autoRecordCalls = it })
            }
        }

        item { Section("البطارية والتشغيل في الخلفية (Realme)") }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardBg)
                    .border(1.dp, Border, RoundedCornerShape(14.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatusRow("تجاهل تحسين البطارية", battOk, "مفعّل", "غير مفعّل")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ Env.requestBattery(ctx) }, colors = ButtonDefaults.buttonColors(containerColor = Teal)) {
                        Text("استثناء البطارية", fontSize = 12.sp, color = Color.Black)
                    }
                    OutlinedButton({ Env.openAppInfo(ctx) }) { Text("معلومات التطبيق", fontSize = 12.sp) }
                }
                Text(
                    "من معلومات التطبيق: البطارية ← السماح بالنشاط في الخلفية، وفعّل «التشغيل التلقائي»، وثبّت التطبيق في قائمة التطبيقات الأخيرة (قفل).",
                    color = Muted,
                    fontSize = 12.sp
                )
            }
        }

        item { Section("مصدر الصوت") }
        items(
            listOf(
                "AUTO" to "تلقائي (يبدأ بـ Voice Recognition ثم يجرّب البقية)",
                "VOICE_RECOGNITION" to "Voice Recognition — موصى به لـ Realme/OPPO",
                "VOICE_COMMUNICATION" to "Voice Communication",
                "MIC" to "Mic",
                "UNPROCESSED" to "Unprocessed"
            )
        ) { (k, l) ->
            Row(
                Modifier.fillMaxWidth().clickable { source = k; Settings.source = k },
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = source == k, onClick = { source = k; Settings.source = k })
                Text(l, color = TextMain, fontSize = 14.sp)
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("التبديل التلقائي عند الصمت (أصفار)", color = TextMain, modifier = Modifier.weight(1f))
                Switch(checked = fallback, onCheckedChange = { fallback = it; Settings.autoFallback = it })
            }
        }

        item { Section("جودة التسجيل (WAV بدون ضغط)") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(16000 to "16 كيلوهرتز", 44100 to "44.1 كيلوهرتز", 48000 to "48 كيلوهرتز").forEach { (v, l) ->
                    FilterChip(selected = sr == v, onClick = { sr = v; Settings.sampleRate = v }, label = { Text(l, fontSize = 11.sp) })
                }
            }
        }

        item { Section("المكتبة") }
        item {
            Button({ picker.launch(arrayOf("audio/*")) }, colors = ButtonDefaults.buttonColors(containerColor = Teal)) {
                Text("استيراد ملفات صوتية", color = Color.Black)
            }
        }
        progress?.let { (d, t) ->
            item {
                Column {
                    Text("جارٍ الاستيراد $d / $t", color = Muted)
                    LinearProgressIndicator(
                        progress = { if (t == 0) 0f else d / t.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                        color = Teal
                    )
                }
            }
        }
        item { TextButton({ confirmClear = true }) { Text("حذف كل التسجيلات", color = Red) } }
        item {
            Text(
                "تأكد من موافقة أطراف المكالمة على التسجيل وفق قوانين بلدك. تختلف استجابة أنظمة أندرويد وأجهزة Realme بين الإصدارات والتطبيقات.",
                color = Muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        containerColor = CardBg,
        title = { Text("حذف الكل؟") },
        text = { Text("لا يمكن التراجع عن هذا الإجراء.") },
        confirmButton = {
            TextButton({
                Player.stop()
                Repo.clear()
                confirmClear = false
            }) { Text("حذف", color = Red) }
        },
        dismissButton = { TextButton({ confirmClear = false }) { Text("إلغاء") } }
    )
}
