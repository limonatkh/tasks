package com.imad.planner

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Settings → خلفية الجوال. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WallSection() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val version = Wall.changes.intValue
    val where = remember(version) { Wall.where(context) }
    val photo = remember(version) { Wall.hasPhoto(context) }
    var asked by remember { mutableStateOf<Int?>(null) }
    var note by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { note = if (Wall.background(context, uri)) "" else "ما قدرت أفتح هالصورة، جرّب وحدة ثانية." }
    }
    if (!Wall.allowed(context)) { Muted("هالجوال ما بيسمح للتطبيقات تغيّر الخلفية."); return }
    Text("مهام اليوم على الخلفية", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0 to "مطفية", Wall.LOCK to "شاشة القفل", Wall.HOME to "الشاشة الرئيسية", (Wall.LOCK or Wall.HOME) to "الثنتين").forEach { (v, name) ->
            FilterChip(selected = where == v, onClick = {
                // A screen that gets our picture for the first time: the one on it now cannot be brought back by the app.
                if (v and where.inv() != 0) asked = v else Wall.choose(context, v)
            }, label = { Text(name) })
        }
    }
    val stopped = remember(version) { Wall.stopped(context) }
    if (stopped != 0) Muted("حطيت خلفية ثانية بإيدك، فوقّفنا خلفية المهام عن " + when (stopped) { Wall.LOCK -> "شاشة القفل"; Wall.HOME -> "الشاشة الرئيسية"; else -> "الشاشتين" } + ". بترجّعها من فوق.")
    val error = remember(version) { Wall.error(context) }
    if (error.isNotBlank()) Text("ما زبطت الخلفية: $error", color = warmText(), style = MaterialTheme.typography.bodyMedium)
    Text("ورا المهام", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !photo, onClick = { scope.launch { Wall.background(context, null) } }, label = { Text("ألوان التطبيق") })
        FilterChip(selected = photo, onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, label = { Text("صورة من الجوال…") })
    }
    if (note.isNotBlank()) Muted(note)
    val picture by produceState<android.graphics.Bitmap?>(null, version) { value = runCatching { Wall.preview(context) }.getOrNull() }
    picture?.let { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Image(it.asImageBitmap(), "شكل الخلفية", Modifier.width(190.dp).clip(RoundedCornerShape(22.dp))) } }
    Muted(if (where == 0) "هيك بتطلع. لسا مطفية." else "بتتحدّث لما تطلع من التطبيق، ومع كل يوم جديد" + (if (PhoneSync.owner(context) != null) "، وكل ساعة تقريبًا مع مهام الكمبيوتر." else "."))
    if (PhoneSync.owner(context) == null) Muted("عشان توصلها مهام الكمبيوتر، سجّل دخول من «التزامن مع الكمبيوتر».")
    if (where and Wall.LOCK != 0) Muted("إذا ما طلعت على القفل، طفّي «شاشة القفل الديناميكية» من إعدادات خلفية الجوال.")
    asked?.let { v ->
        AlertDialog(onDismissRequest = { asked = null }, title = { Text("تتغيّر خلفية الجوال؟") },
            text = { Text("التطبيق ما بيقدر يحفظ خلفيتك الحالية. إذا طفّيتها بعدين بترجع خلفية الجوال الأصلية، وصورتك بترجّعها إنت من المعرض." +
                (if (v and Wall.LOCK != 0) "\n\nأسماء مهامك رح تبيّن على شاشة القفل لأي حدا بيشوف الجوال." else "")) },
            confirmButton = { TextButton(onClick = { asked = null; Wall.choose(context, v) }) { Text("غيّرها") } },
            dismissButton = { TextButton(onClick = { asked = null }) { Text("إلغاء") } })
    }
}
