package com.wordlens.app.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.dp

/**
 * 悬浮胶囊底栏时，页面内容底部需要留出的空白（标准导航栏模式为 0，
 * 因为 Scaffold 的 bottomBar 已经把空间占好了）。
 * 用 contentPadding / 末尾 Spacer 的方式留，内容才能滚到胶囊下面。
 */
val LocalBottomBarInset = compositionLocalOf { 0.dp }
