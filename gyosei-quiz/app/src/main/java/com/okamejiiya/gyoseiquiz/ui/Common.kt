package com.okamejiiya.gyoseiquiz.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.okamejiiya.gyoseiquiz.domain.Question
import com.okamejiiya.gyoseiquiz.domain.TrueFalse
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** 正解・不正解の色（ダイナミックカラーでも意味が伝わるよう固定色にする） */
object QuizColors {
    @Composable
    fun correct(): Color = if (isSystemInDarkTheme()) Color(0xFF81C784) else Color(0xFF2E7D32)

    @Composable
    fun wrong(): Color = if (isSystemInDarkTheme()) Color(0xFFE57373) else Color(0xFFC62828)

    @Composable
    fun revision(): Color = if (isSystemInDarkTheme()) Color(0xFFFFB74D) else Color(0xFFE65100)
}

/** 小さなラベル（科目・論点・改正ありなど） */
@Composable
fun Tag(text: String, color: Color = MaterialTheme.colorScheme.secondaryContainer, textColor: Color = MaterialTheme.colorScheme.onSecondaryContainer) {
    Surface(color = color, shape = MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = textColor, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("yyyy/MM/dd")

fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().format(dateFormat)

/** 「2020-04-01」を「2020年4月1日」に */
fun formatIsoDate(iso: String): String {
    val p = iso.split("-")
    if (p.size != 3) return iso
    val (y, m, d) = p.map { it.toIntOrNull() ?: return iso }
    return "${y}年${m}月${d}日"
}

fun percent(rate: Double?): String = rate?.let { "${Math.round(it * 100)}%" } ?: "—"

/** 肢番号（本試験の表記に合わせて 1〜5） */
fun choiceLabel(index: Int): String = "${index + 1}"

/** 一覧に出す問題文。○×問題は前置き（「次の記述は…」）を省いて記述そのものを出す */
fun listText(q: Question): String =
    if (TrueFalse.isTrueFalseId(q.id)) q.stem.substringAfter("\n\n") else q.stem
