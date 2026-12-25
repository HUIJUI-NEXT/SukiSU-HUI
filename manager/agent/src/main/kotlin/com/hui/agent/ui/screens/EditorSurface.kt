package com.hui.agent.ui.screens

import android.graphics.Typeface
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.hui.agent.ui.components.observeDocument
import com.hui.agent.ui.components.setSelectionCompat
import com.hui.agent.ui.components.setSelectionRangeCompat
import com.hui.agent.ui.components.setTextCompat
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.LocalReduceMotion
import io.github.rosemoe.sora.text.LineSeparator
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.schemes.SchemeDarcula
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class EditorTool { Search, Line }

/** Never retained in the ViewModel. One document and one native View per binding. */
internal class EditorBinding(val document: EditorDocument) {
    var editor by mutableStateOf<CodeEditor?>(null)
        private set
    private var unsubscribe: (() -> Unit)? = null

    fun attach(view: CodeEditor): Boolean {
        val text = document.text
        if (!view.setTextCompat(text)) return false
        view.lineSeparator = when {
            "\r\n" in text -> LineSeparator.CRLF
            '\r' in text -> LineSeparator.CR
            else -> LineSeparator.LF
        }
        view.setSelectionRangeCompat(document.start, document.end)
        unsubscribe = view.observeDocument(document::edit, document::select)
        editor = view
        return true
    }

    fun release(view: CodeEditor) {
        if (editor === view) {
            unsubscribe?.invoke()
            unsubscribe = null
            editor = null
        }
        view.release()
    }
}

@Composable
internal fun EditorSurface(binding: EditorBinding, wrap: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val reduced = LocalReduceMotion.current
    var failed by remember(binding) { mutableStateOf(false) }
    if (failed) {
        Box(modifier, contentAlignment = Alignment.Center) {
            TextButton(onClick = { failed = false }) { Text("无法载入编辑区，点此重试") }
        }
        return
    }
    key(binding) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                CodeEditor(context).apply {
                    contentDescription = "编辑 ${binding.document.path}"
                    setTextSize(14f)
                    typefaceText = Typeface.MONOSPACE
                    typefaceLineNumber = Typeface.MONOSPACE
                    setLineNumberEnabled(true)
                    setPinLineNumber(true)
                    setLineSpacing(0f, 1.18f)
                    setLigatureEnabled(false)
                    setDividerMargin(dpUnit * 9)
                    setLineNumberMarginLeft(dpUnit * 9)
                    if (!binding.attach(this)) failed = true
                }
            },
            onRelease = binding::release,
            // Only presentation belongs here. Reapplying text on recomposition destroys the IME,
            // cursor, undo history, and edits not yet rendered by Compose.
            update = { view ->
                if (view.isWordwrap != wrap) view.setWordwrap(wrap)
                view.setCursorAnimationEnabled(!reduced)
                if (view.colorScheme.isDark != dark || view.colorScheme === EditorColorScheme.getDefault()) {
                    view.colorScheme = if (dark) SchemeDarcula() else EditorColorScheme()
                }
                with(view.colorScheme) {
                    setColor(EditorColorScheme.WHOLE_BACKGROUND, colors.surface.toArgb())
                    setColor(EditorColorScheme.TEXT_NORMAL, colors.onSurface.toArgb())
                    setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND, colors.surfaceContainerLow.toArgb())
                    setColor(EditorColorScheme.LINE_NUMBER, colors.onSurfaceVariant.toArgb())
                    setColor(EditorColorScheme.LINE_NUMBER_CURRENT, colors.primary.toArgb())
                    setColor(EditorColorScheme.LINE_DIVIDER, colors.outlineVariant.toArgb())
                    setColor(EditorColorScheme.CURRENT_LINE, colors.primary.copy(alpha = .07f).toArgb())
                    setColor(EditorColorScheme.SELECTION_INSERT, colors.primary.toArgb())
                    setColor(EditorColorScheme.SELECTION_HANDLE, colors.primary.toArgb())
                    setColor(EditorColorScheme.SELECTED_TEXT_BACKGROUND, colors.primary.copy(alpha = .22f).toArgb())
                    setColor(EditorColorScheme.TEXT_SELECTED, colors.onSurface.toArgb())
                }
            },
        )
    }
}

@Composable
internal fun EditorSearch(binding: EditorBinding, onClose: () -> Unit, onNotice: (String) -> Unit) {
    val document = binding.document
    val view = binding.editor
    val focus = remember { FocusRequester() }
    var term by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf(false) }
    var replacement by remember { mutableStateOf("") }
    var requested by remember(document) { mutableIntStateOf(0) }
    val text = document.text
    var hits by remember(document, text, term, requested) { mutableStateOf<EditorHits?>(null) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(view, text, term, requested) {
        hits = null
        if (view == null || term.isEmpty()) return@LaunchedEffect
        val query = term
        val index = requested
        val result = withContext(Dispatchers.Default) { editorHits(text, query, index) }
        if (document.text != text || view.isReleased) return@LaunchedEffect
        hits = result
        if (result.offset >= 0) view.setSelectionRangeCompat(result.offset, result.offset + query.length)
    }
    val current = hits
    val found = view != null && current != null && current.count > 0
    fun move(delta: Int) {
        if (found) {
            requested = (current.index + delta + current.count) % current.count
            if (current.count == 1) view.setSelectionRangeCompat(current.offset, current.offset + term.length)
        }
    }
    fun apply(all: Boolean) {
        if (!found || term.isEmpty() || text != document.text || !text.startsWith(term, current.offset)) return
        val count = if (all) current.count else 1
        val size = text.length + (replacement.length - term.length).toLong() * count
        if (size > EDITOR_BYTE_LIMIT) return onNotice("替换后的文件过大，请缩小范围")
        if (all) {
            view.text.replace(0, text.length, text.replace(term, replacement))
            requested = 0
        } else {
            view.text.replace(current.offset, current.offset + term.length, replacement)
            requested = current.index
        }
        hits = null
        onNotice("已替换 $count 处")
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = term, onValueChange = { term = it; requested = 0 },
                modifier = Modifier.weight(1f).focusRequester(focus), shape = HuiShapes.card,
                placeholder = { Text("查找", maxLines = 1) }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { move(1) }),
            )
            IconButton(onClick = { move(-1) }, enabled = found) { Icon(Icons.Rounded.ExpandLess, "上一处") }
            IconButton(onClick = { move(1) }, enabled = found) { Icon(Icons.Rounded.ExpandMore, "下一处") }
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "关闭查找") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { replace = !replace }) {
                Icon(Icons.Rounded.FindReplace, null, Modifier.size(18.dp))
                Text(if (replace) " 收起替换" else " 替换")
            }
            Text(
                when {
                    term.isEmpty() -> "区分大小写"
                    current == null -> "查找中…"
                    current.count == 0 -> "未找到匹配项"
                    else -> "${current.index + 1} / ${current.count}"
                },
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        if (replace) Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = replacement, onValueChange = { replacement = it }, singleLine = true,
                modifier = Modifier.weight(1f), shape = HuiShapes.card, placeholder = { Text("替换为", maxLines = 1) },
            )
            val canReplace = found && term != replacement
            TextButton(onClick = { apply(false) }, enabled = canReplace) { Text("替换") }
            TextButton(onClick = { apply(true) }, enabled = canReplace) { Text("全部替换") }
        }
    }
}

@Composable
internal fun EditorLineJump(binding: EditorBinding, onClose: () -> Unit) {
    val view = binding.editor
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var number by remember(binding) { mutableStateOf("") }
    val target = number.toIntOrNull()
    val valid = view != null && target != null && target in 1..binding.document.lines
    fun jump() {
        if (view == null || target == null || target !in 1..view.lineCount) return
        focusManager.clearFocus()
        view.setSelectionCompat(view.text.getCharIndex(target - 1, 0))
        onClose()
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = number, onValueChange = { number = it.filter(Char::isDigit).take(9) },
            singleLine = true, modifier = Modifier.weight(1f).focusRequester(focus), shape = HuiShapes.card,
            label = { Text("行号 1 – ${binding.document.lines}") }, isError = number.isNotEmpty() && !valid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { jump() }),
        )
        TextButton(onClick = ::jump, enabled = valid) { Text("定位") }
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "关闭定位") }
    }
}

@Composable
internal fun EditorStatus(document: EditorDocument) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelMedium) {
            Text(if (document.dirty) "未保存" else "已保存", color = if (document.dirty) colors.primary else colors.onSurfaceVariant)
            Text("${document.line + 1} 行 · ${document.column + 1} 列", color = colors.onSurfaceVariant)
            Text("共 ${document.lines} 行", color = colors.onSurfaceVariant)
            Text("${document.text.length} 字符", color = colors.onSurfaceVariant)
            Text("UTF-8", color = colors.onSurfaceVariant)
        }
    }
}
