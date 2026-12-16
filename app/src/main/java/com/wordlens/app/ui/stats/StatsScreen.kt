package com.wordlens.app.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wordlens.app.data.db.AppDatabase
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** 学习统计：今日查词、新增、连续天数、正确率、掌握分布、近 90 天热力 */
@Composable
fun StatsScreen(
    stats: AppDatabase.Stats?,
    onBack: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "学习统计",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onBack) { Text("关闭") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            if (stats == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("统计中…", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                return@Column
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                // 顶部三个关键数字
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigStat("今日查词", stats.lookedToday.toString(), Modifier.weight(1f))
                    BigStat("今日复习", stats.reviewedToday.toString(), Modifier.weight(1f))
                    BigStat("连续天数", stats.streak.toString(), Modifier.weight(1f))
                }
                Spacer(Modifier.height(14.dp))

                Card {
                    Title("生词本")
                    Kv("词库总量", "${stats.savedTotal} 个")
                    Kv("待复习", "${stats.dueNow} 个")
                    Kv("今日新增", "${stats.addedToday} 个")
                    Kv("本周新增", "${stats.addedWeek} 个")
                    Kv(
                        "复习正确率",
                        if (stats.accuracy < 0) "还没有复习记录" else "${stats.accuracy}%（共 ${stats.reviewCount} 次）"
                    )
                }
                Spacer(Modifier.height(12.dp))

                Card {
                    Title("掌握分布")
                    val labels = listOf("新词", "1 天", "2 天", "4 天", "7 天", "15 天", "30 天")
                    val max = (stats.boxCounts.maxOrNull() ?: 0).coerceAtLeast(1)
                    stats.boxCounts.forEachIndexed { i, n ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                labels[i],
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.width(52.dp)
                            )
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(12.dp)
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier
                                        .fillMaxWidth(fraction = n.toFloat() / max)
                                        .height(12.dp)
                                ) {}
                            }
                            Text(
                                " $n",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(40.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "间隔越往后，说明记得越牢",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(12.dp))

                Card {
                    Title("最近 90 天")
                    Heatmap(stats.activeDays.toSet())
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "有查词、加词或复习的日子会被点亮",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun BigStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
    ) {
        Column(
            Modifier.padding(vertical = 12.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Card(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), content = content)
    }
}

@Composable
private fun Title(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun Kv(k: String, v: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            k,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(v, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

/** 近 90 天小方格热力图：7 列（周）× N 行 */
@Composable
private fun Heatmap(active: Set<String>) {
    val fmt = DateTimeFormatter.ISO_LOCAL_DATE
    val today = LocalDate.now()
    // 从 89 天前那天开始，按周排列
    val start = today.minusDays(89)
    val cells = (0..89).map { start.plusDays(it.toLong()) }
    val onColor = MaterialTheme.colorScheme.primary
    val offColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Canvas(Modifier.fillMaxWidth().height(72.dp)) {
        val cols = 13
        val rows = 7
        val gap = size.width * 0.008f
        val cell = minOf(
            (size.width - gap * (cols - 1)) / cols,
            (size.height - gap * (rows - 1)) / rows
        )
        val x0 = 0f
        val y0 = 0f
        cells.forEachIndexed { i, d ->
            val col = i / rows
            val row = i % rows
            drawRoundRect(
                color = if (active.contains(d.format(fmt))) onColor else offColor,
                topLeft = Offset(x0 + col * (cell + gap), y0 + row * (cell + gap)),
                size = Size(cell, cell),
                cornerRadius = CornerRadius(cell * 0.22f)
            )
        }
    }
}
