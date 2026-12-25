package com.hui.agent.ui.components

import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor

/** Sora 0.23.5 的双参是零基行、列，不是两个 UTF-16 偏移量。 */
fun CodeEditor.setSelectionCompat(offset: Int) {
    setSelectionRangeCompat(offset, offset)
}

internal fun CodeEditor.setSelectionRangeCompat(start: Int, end: Int) {
    val content = text
    val left = content.indexer.getCharPosition(start.coerceIn(0, content.length))
    val right = content.indexer.getCharPosition(end.coerceIn(left.index, content.length))
    if (left.index == right.index) setSelection(left.line, left.column)
    else setSelectionRegion(left.line, left.column, right.line, right.column)
}

/** 仅在装入文档时调用；普通编辑、替换、撤销都由同一条事件流回写。 */
fun CodeEditor.setTextCompat(text: String): Boolean =
    runCatching { setText(text as CharSequence) }.isSuccess

/** 监听器随当前原生 View 释放；绑定的回调始终属于创建时的文档，而非某个可变的活动路径。 */
internal fun CodeEditor.observeDocument(
    onText: (text: String, lineCount: Int) -> Unit,
    onSelection: (start: Int, end: Int, line: Int, column: Int) -> Unit,
): () -> Unit {
    val edits = subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
        onText(text.toString(), lineCount)
    }
    val selections = subscribeEvent(SelectionChangeEvent::class.java) { event, _ ->
        onSelection(event.left.index, event.right.index, event.right.line, event.right.column)
    }
    return {
        edits.unsubscribe()
        selections.unsubscribe()
    }
}
