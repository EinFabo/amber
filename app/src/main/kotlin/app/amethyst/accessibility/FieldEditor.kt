package app.amethyst.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import app.amethyst.core.bubble.TextFieldKind
import app.amethyst.core.commands.CommandOutcome
import app.amethyst.core.commands.CommandTrace
import app.amethyst.core.commands.LineBreakPlan
import app.amethyst.core.commands.TextEdit
import app.amethyst.core.commands.TextEdits
import app.amethyst.core.insert.FieldText
import app.amethyst.core.insert.UndoLast
import app.amethyst.core.text.FieldState
import kotlinx.coroutines.delay

/**
 * The text commands: changes to the field the user is writing in, worked out by [TextEdits]
 * and written the ways a dictation is - the service's input connection (Android 13+), the
 * field's own node actions. Only an editable field that is not a password field, and only the
 * one the command was started in (checked before, [app.amethyst.core.commands.EditTarget]).
 * Its text is read for the command that needs it and goes nowhere - not to logcat, not into a
 * message, not into the [CommandTrace], which gets how the field was reached and what changed
 * as counts only.
 */
class FieldEditor(private val service: AccessibilityService, private val inserter: TextInserter) {

    suspend fun apply(edit: TextEdit, times: Int, trace: CommandTrace): CommandOutcome {
        val field = find()
        if (field == null) {
            trace.note("field: none found - no focused node, no input connection")
            return CommandOutcome.Failed("No text field has the cursor - tap into one first.")
        }
        trace.note("field: ${field.reached}")
        if (field.secret) {
            trace.note("field: a password field - refused")
            return CommandOutcome.Refused("Not in a password field.")
        }
        return when (edit) {
            TextEdit.DELETE_WORD -> deleteWords(field, times, trace)
            TextEdit.SELECT_ALL -> selectAll(field, trace)
            TextEdit.COPY -> clipboard(field, AccessibilityNodeInfo.ACTION_COPY, android.R.id.copy, "Copied", selection = true, trace)
            TextEdit.CUT -> clipboard(field, AccessibilityNodeInfo.ACTION_CUT, android.R.id.cut, "Cut", selection = true, trace)
            TextEdit.PASTE -> clipboard(field, AccessibilityNodeInfo.ACTION_PASTE, android.R.id.paste, "Pasted", selection = false, trace)
            TextEdit.NEW_LINE -> newLine(field, trace)
        }
    }

    /** What "Undo last" came to. */
    enum class Undo { DONE, CHANGED, FAILED }

    /**
     * Takes [last] out of the field with the cursor again - only in its app, never in a password
     * field, and only while it still stands right before the cursor ([UndoLast]). Through the
     * input connection where there is one (as a keyboard deletes), else by rewriting the node.
     * Where the connection's read stopped before the field's start ([UndoLast.cutShort]) and so
     * before the dictation's, the node - which holds the whole field - decides. Every outcome is
     * logged with its path and lengths, never the text.
     */
    suspend fun undo(last: UndoLast.Insertion): Undo {
        val length = last.fragment.length
        val field = find() ?: return undone(Undo.FAILED, "no field has the cursor")
        if (field.secret) return undone(Undo.FAILED, "a password field")
        val keys = field.keys
        // What the connection read before the cursor, when that stopped short of the dictation.
        var shortRead: String? = null
        if (keys != null) {
            val asked = maxOf(length + UNDO_MARGIN, TEXT_AROUND)
            val around = keys.surrounding(asked)
            if (around == null) {
                Log.i(TAG, "undo: the input connection handed back no text, trying the node")
            } else {
                if (around.packageName != null && around.packageName != last.packageName) {
                    return undone(Undo.CHANGED, "the input connection is another app's field")
                }
                val before = around.surrounding.beforeCursor()
                // An empty read, or one from the field's start, is no short read: fewer characters
                // than the dictation there means the field changed, or the focused node is another
                // field than the connection's - the node's count would delete the wrong text.
                val cut = UndoLast.cutShort(before, around.surrounding.offset, asked)
                when (val match = UndoLast.match(before, last, fieldStart = !cut)) {
                    is UndoLast.Match.Found -> return deleteBefore(keys, before, match.chars, length, "")
                    UndoLast.Match.Different -> return undone(
                        Undo.CHANGED,
                        "via the input connection, the ${before.length} characters before the cursor no longer end with the $length of the dictation",
                    )
                    UndoLast.Match.TooShort -> if (!cut) {
                        return undone(
                            Undo.CHANGED,
                            "via the input connection, the ${before.length} characters before the cursor (read from offset ${around.surrounding.offset}) are fewer than the $length of the dictation",
                        )
                    } else {
                        shortRead = before
                        Log.i(TAG, "undo: the input connection read ${before.length} characters before the cursor, the dictation has $length - trying the node")
                    }
                }
            }
        }
        val node = field.node
            ?: return undone(Undo.FAILED, if (shortRead != null) "the input connection read too little, and no node to check" else "no node for the field")
        if (node.packageName?.toString() != last.packageName) return undone(Undo.CHANGED, "the node is another app's field")
        val state = read(node) ?: return undone(Undo.FAILED, "the node could not be read")
        val start = minOf(state.selectionStart, state.selectionEnd).coerceIn(0, state.text.length)
        val end = maxOf(state.selectionStart, state.selectionEnd).coerceIn(0, state.text.length)
        if (start != end) return undone(Undo.CHANGED, "the node has ${end - start} characters selected")
        val chars = when (val match = UndoLast.match(state.text.substring(0, start), last)) {
            is UndoLast.Match.Found -> match.chars
            UndoLast.Match.TooShort -> return undone(Undo.CHANGED, "via the node, the $start characters before the cursor are fewer than the $length of the dictation")
            UndoLast.Match.Different -> return undone(Undo.CHANGED, "via the node, the $start characters before the cursor no longer end with the $length of the dictation")
        }
        // The connection only read too little; the node shows all of it there. Deleted as a
        // keyboard would, which every app keeps - the end it read matched the dictation too.
        if (keys != null && shortRead != null) return deleteBefore(keys, shortRead, chars, length, ", counted on the node")
        val result = FieldState(state.text.removeRange(start - chars, start), start - chars)
        val written = write(node, result, "undone", CommandTrace()) is CommandOutcome.Done
        return undone(if (written) Undo.DONE else Undo.FAILED, "via the node, $chars characters for the $length of the dictation, ${if (written) "written" else "refused"}")
    }

    /**
     * Deletes [chars] before the cursor through the connection, and checks the text before it
     * changed. The check reads less than [before] may hold (a dictation of over a thousand
     * characters): unchanged, it reads [before]'s end. Nothing left before the cursor proves
     * the delete only where there was something before it.
     */
    private suspend fun deleteBefore(keys: Keys, before: String, chars: Int, length: Int, how: String): Undo {
        keys.deleteBefore(chars)
        val changed = verified(keys) { after -> after.beforeCursor().let { before.isNotEmpty() && (it.isEmpty() || !before.endsWith(it)) } }
        return undone(
            if (changed) Undo.DONE else Undo.FAILED,
            "via the input connection$how, $chars characters for the $length of the dictation, ${if (changed) "taken" else "not taken"}",
        )
    }

    /** One line per "Undo last", whatever came of it - the path and lengths, never the text. */
    private fun undone(result: Undo, how: String): Undo {
        Log.i(TAG, "undo ${result.name.lowercase()}: $how")
        return result
    }

    /**
     * The field with the cursor: its node, and from Android 13 the input connection bound to it.
     * [reached] says how, for Diagnostics - never what the field holds.
     */
    private class Field(
        val node: AccessibilityNodeInfo?,
        val keys: Keys?,
        val secret: Boolean,
        val takesLineBreaks: Boolean,
        val reached: String,
    )

    /**
     * The field with the cursor, looked for in a dictation's order: the node Android reports as
     * having input focus, with the input connection only if it belongs to the same app; else
     * (Android 13+) the input connection - bound to the very field the keyboard types into -
     * with a searched node only from that app; else a searched node only in the window in use.
     * Never a field in another window: in split screen the other half may have one focused too.
     */
    private fun find(): Field? {
        val focused = inserter.inputFocus()
        val focusedPackage = focused?.packageName?.toString()
        val bound = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> null
            // A focused node that does not say whose it is: no connection to match it with.
            focused != null && focusedPackage == null -> null
            else -> ConnectionKeys.bound(service, expectedPackage = focusedPackage)
        }
        val node = focused ?: inserter.searchFocusedEditable(owner = bound?.packageName)
        if (node == null && bound == null) return null
        val packageName = node?.packageName?.toString() ?: bound?.packageName ?: return null
        val secret = (node != null && TextFieldKind.of(node.inputType, node.isPassword) == TextFieldKind.SECRET) ||
            bound?.kind == TextFieldKind.SECRET
        val reached = listOfNotNull(
            node?.let { (if (it == focused) "the input-focus node" else "a searched node") + " (${it.className?.toString()?.substringAfterLast('.') ?: "unnamed"})" },
            bound?.let { "the input connection" },
        ).joinToString(" and ") + " in $packageName"
        return Field(node, bound?.keys, secret, inserter.takesLineBreaks(packageName, node), reached)
    }

    private suspend fun deleteWords(field: Field, count: Int, trace: CommandTrace): CommandOutcome {
        val did = if (count == 1) "Deleted the last word" else "Deleted $count words"
        val keys = field.keys
        val before = keys?.surrounding()
        if (keys != null && before != null) {
            val chars = TextEdits.charsBeforeCursor(before.state, count)
            if (chars == 0) {
                trace.note("delete via the input connection: nothing before the cursor")
                return CommandOutcome.Failed(NOTHING_BEFORE)
            }
            val cursor = before.beforeCursor().length
            val words = wordCount(before.state.text.substring(cursor - chars, cursor))
            keys.deleteBefore(chars)
            val changed = verified(keys) { after -> after.beforeCursor() != before.beforeCursor() }
            trace.note(
                "delete via the input connection: ${words(words)} ($chars characters) - " +
                    if (changed) "the field took it" else "the field did not take it",
            )
            return if (changed) CommandOutcome.Done(did) else CommandOutcome.Failed(NOT_TAKEN)
        }
        val node = field.node
        if (node == null) {
            trace.note("delete: no input connection and no node to write to")
            return CommandOutcome.Failed(NOT_EDITABLE)
        }
        val state = read(node)
        if (state == null) {
            trace.note("delete via the node: the field cannot be read")
            return CommandOutcome.Failed(UNREADABLE)
        }
        val result = TextEdits.deleteWords(state, count)
        if (result == state) {
            trace.note("delete via the node: nothing before the cursor")
            return CommandOutcome.Failed(NOTHING_BEFORE)
        }
        val start = minOf(state.selectionStart, state.selectionEnd).coerceIn(0, state.text.length)
        val chars = state.text.length - result.text.length
        trace.note("delete via the node: ${words(wordCount(state.text.substring(start - chars, start)))} ($chars characters)")
        return write(node, result, did, trace)
    }

    /** How many words [text] has - a count for Diagnostics, the words themselves go nowhere. */
    private fun wordCount(text: String): Int = text.split(WHITESPACE).count { it.isNotEmpty() }

    private fun words(n: Int) = if (n == 1) "1 word" else "$n words"

    /**
     * Where Enter would send or move on, a line break is not typed: it might do just that. A
     * selection stays - the break goes behind it, not over it ([TextEdits.lineBreakPlan]) - and
     * "New line" is said only once the break is there.
     */
    private suspend fun newLine(field: Field, trace: CommandTrace): CommandOutcome {
        if (!field.takesLineBreaks) {
            trace.note("new line: Enter sends or moves on in this field - refused")
            return CommandOutcome.Refused("Enter sends or moves on in this field - no new line here.")
        }
        val keys = field.keys
        val before = keys?.surrounding()
        if (keys != null && before != null) {
            val plan = TextEdits.lineBreakPlan(before.state, before.offset)
            when (plan) {
                LineBreakPlan.AtCursor -> {
                    trace.note("new line via the input connection: at the cursor")
                    keys.type("\n")
                }
                is LineBreakPlan.After -> {
                    trace.note("new line via the input connection: behind the selection")
                    keys.select(plan.position, plan.position)
                    keys.type("\n")
                }
                // The connection cannot tell where the selection ends in the field; the node can.
                LineBreakPlan.Unknown -> {
                    trace.note("new line: the input connection does not say where the selection ends - the node's way")
                    return newLineByNode(field, trace)
                        ?: CommandOutcome.Failed("This field does not say where the selection ends - tap where the new line goes.")
                }
            }
            if (verified(keys) { after -> TextEdits.lineBreakLanded(before.state, after.state) }) {
                trace.note("new line: the break arrived")
                return CommandOutcome.Done("New line")
            }
            trace.note("new line: the break did not arrive where it belongs")
            // Typed but not taken: the selection as it was, not collapsed by the move.
            if (plan is LineBreakPlan.After) {
                keys.select(before.offset + before.state.selectionStart, before.offset + before.state.selectionEnd)
            }
            return CommandOutcome.Failed(NOT_TAKEN)
        }
        return newLineByNode(field, trace) ?: CommandOutcome.Failed(NOT_EDITABLE).also {
            trace.note("new line: no input connection and no node to write to")
        }
    }

    /** The node's way: the whole text with the break in it. Null without a node. */
    private fun newLineByNode(field: Field, trace: CommandTrace): CommandOutcome? {
        val node = field.node ?: return null
        val state = read(node)
        if (state == null) {
            trace.note("new line via the node: the field cannot be read")
            return CommandOutcome.Failed(UNREADABLE)
        }
        trace.note("new line via the node: the text set again with the break in it")
        return write(node, TextEdits.newLine(state), "New line", trace)
    }

    private fun selectAll(field: Field, trace: CommandTrace): CommandOutcome {
        val node = field.node
        if (node != null && node.offers(AccessibilityNodeInfo.ACTION_SET_SELECTION)) {
            val length = read(node)?.text?.length
            if (length == null) {
                trace.note("select all via the node: the field cannot be read")
                return CommandOutcome.Failed(UNREADABLE)
            }
            val taken = select(node, 0, length)
            trace.note("select all via the node: $length characters - ${if (taken) "taken" else "refused"}")
            return if (taken) CommandOutcome.Done("Selected all") else CommandOutcome.Failed(NOT_TAKEN)
        }
        val keys = field.keys
        if (keys == null) {
            trace.note("select all: the node offers no selection and there is no input connection")
            return CommandOutcome.Failed(NOT_OFFERED)
        }
        keys.contextMenu(android.R.id.selectAll)
        trace.note("select all via the input connection's menu action (it reports nothing back)")
        return CommandOutcome.Done("Selected all")
    }

    /**
     * Copy, cut and paste: the node's own action where the field offers it - it says whether it
     * worked, and Compose fields know these only as node actions - else the input connection's.
     */
    private fun clipboard(field: Field, nodeAction: Int, menuItem: Int, done: String, selection: Boolean, trace: CommandTrace): CommandOutcome {
        val node = field.node
        val what = done.lowercase()
        if (selection) {
            val state = node?.let(::read) ?: field.keys?.surrounding()?.state
            when {
                state == null -> trace.note("selection: not readable - tried anyway")
                state.selectionStart == state.selectionEnd -> {
                    trace.note("selection: nothing selected")
                    return CommandOutcome.Failed("Nothing is selected - say “select all” first.")
                }
                else -> trace.note("selection: ${kotlin.math.abs(state.selectionEnd - state.selectionStart)} characters")
            }
        }
        if (node != null && node.offers(nodeAction)) {
            val taken = node.performAction(nodeAction)
            trace.note("$what via the node's action: ${if (taken) "taken" else "refused"}")
            return if (taken) CommandOutcome.Done(done) else CommandOutcome.Failed(NOT_TAKEN)
        }
        val keys = field.keys
        if (keys == null) {
            trace.note("$what: the node does not offer it and there is no input connection")
            return CommandOutcome.Failed(NOT_OFFERED)
        }
        keys.contextMenu(menuItem)
        trace.note("$what via the input connection's menu action (it reports nothing back)")
        return CommandOutcome.Done(done)
    }

    /**
     * An input connection reports nothing back and its changes travel asynchronously, so the
     * field is read again until [arrived] says the change is there. Unreadable afterwards:
     * done, as far as anyone can tell.
     */
    private suspend fun verified(keys: Keys, arrived: (Surrounding) -> Boolean): Boolean {
        repeat(VERIFY_ATTEMPTS) { attempt ->
            val after = keys.surrounding() ?: return true
            if (arrived(after)) return true
            if (attempt < VERIFY_ATTEMPTS - 1) delay(VERIFY_INTERVAL_MS)
        }
        return false
    }

    /**
     * The node's text and selection; a field showing its placeholder is empty, also one that
     * only hands out its hint as text ([FieldText.contents]) or offers nothing on the text it
     * hands out ([TextInserter.placeholderAsText]), as the insertion reads it.
     */
    private fun read(node: AccessibilityNodeInfo): FieldState? {
        if (!node.refresh()) return null
        val start = node.textSelectionStart
        val end = node.textSelectionEnd
        val text = FieldText.contents(
            node.text, node.hintText, node.isShowingHintText, start, end,
            editorEmpty = TextInserter.placeholderAsText(node).takeIf { it },
        )
        return if (start in 0..text.length && end in 0..text.length) FieldState(text, start, end) else FieldState(text, text.length)
    }

    private fun write(node: AccessibilityNodeInfo, result: FieldState, done: String, trace: CommandTrace): CommandOutcome {
        val text = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, result.text) }
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text)) {
            trace.note("set text on the node: refused")
            return CommandOutcome.Failed(NOT_TAKEN)
        }
        select(node, result.selectionStart, result.selectionEnd)
        val landed = read(node)?.text == result.text
        trace.note("set text on the node: taken, read back ${if (landed) "as intended" else "different from what was set"}")
        return if (landed) CommandOutcome.Done(done) else CommandOutcome.Failed(NOT_TAKEN)
    }

    private fun select(node: AccessibilityNodeInfo, start: Int, end: Int): Boolean {
        val range = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, range)
    }

    private fun AccessibilityNodeInfo.offers(action: Int): Boolean = actionList.any { it.id == action }

    /** Some text around the cursor, [offset] where it starts in the field. */
    private class Surrounding(val state: FieldState, val offset: Int) {
        fun beforeCursor(): String = state.text.substring(0, minOf(state.selectionStart, state.selectionEnd).coerceIn(0, state.text.length))
    }

    /** Text around the cursor as the connection read it, and whose field it is if known. */
    private class Around(val surrounding: Surrounding, val packageName: String?)

    /** What a keyboard can do in the field: the service's input connection, Android 13+. */
    private interface Keys {
        fun surrounding(): Surrounding?
        fun surrounding(before: Int): Around?
        fun deleteBefore(chars: Int)
        fun select(start: Int, end: Int)
        fun type(text: String)
        fun contextMenu(id: Int)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class ConnectionKeys(
        private val connection: InputMethod.AccessibilityInputConnection,
        private val owner: String? = null,
    ) : Keys {

        override fun surrounding(): Surrounding? = surrounding(TEXT_AROUND)?.surrounding

        override fun surrounding(before: Int): Around? = runCatching {
            connection.getSurroundingText(maxOf(before, TEXT_AROUND), 0, 0)?.let { around ->
                Around(Surrounding(FieldState(around.text.toString(), around.selectionStart, around.selectionEnd), around.offset), owner)
            }
        }.getOrNull()

        override fun deleteBefore(chars: Int) = connection.deleteSurroundingText(chars, 0)

        override fun select(start: Int, end: Int) = connection.setSelection(start, end)

        override fun type(text: String) = connection.commitText(text, 1, null)

        override fun contextMenu(id: Int) = connection.performContextMenuAction(id)

        /** The connection, its field's kind and owner - [expectedPackage]'s only, if one is given. */
        class Bound(val keys: Keys, val kind: TextFieldKind, val packageName: String)

        companion object {
            fun bound(service: AccessibilityService, expectedPackage: String?): Bound? {
                val input = TextInserter.boundInput(service, expectedPackage) ?: return null
                val kind = TextFieldKind.of(input.editor.inputType)
                if (kind == TextFieldKind.NONE) return null
                val connection = input.connection ?: return null
                return Bound(ConnectionKeys(connection, input.owner), kind, input.owner)
            }
        }
    }

    private companion object {
        const val TAG = "Embersay"

        /** Enough for twenty long words before the cursor. */
        const val TEXT_AROUND = 1_000

        /** Read a little more than the dictation, so its first character is surely in what is read. */
        const val UNDO_MARGIN = 16
        const val VERIFY_ATTEMPTS = 6
        const val VERIFY_INTERVAL_MS = 50L

        val WHITESPACE = Regex("\\s+")

        const val NOTHING_BEFORE = "Nothing to delete before the cursor."
        const val NOT_TAKEN = "The field did not take the change."
        const val NOT_EDITABLE = "This field cannot be edited by voice."
        const val NOT_OFFERED = "This field does not offer that."
        const val UNREADABLE = "The field cannot be read just now."
    }
}
