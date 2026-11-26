package app.amethyst.core.insert

/**
 * What a field's accessibility node says about its text, read the way the insertion needs it.
 * Android's node is behind plain values here, so each case is a test.
 */
object FieldText {

    /** The class name of an editable text field: EditText and its kin, Compose's, Chrome's inputs. */
    const val EDIT_TEXT = "android.widget.EditText"

    /**
     * The framework's EditTexts that report a name of their own: AutoCompleteTextView from
     * Android 15 on (search boxes, address fields, Material's dropdowns) and
     * MultiAutoCompleteTextView (recipient fields). Plain fields, written back as well as any.
     */
    private val PLAIN_EDIT_TEXTS = setOf(
        EDIT_TEXT,
        "android.widget.AutoCompleteTextView",
        "android.widget.MultiAutoCompleteTextView",
    )

    /**
     * The text a field holds, without its placeholder: a field showing its hint reports the
     * hint as its text, and the words would be spliced onto "Message" or "Type a note". Most
     * fields say so ([showingHint]); some only hand out text equal to their [hint]. That counts
     * as empty while the cursor stands at the start (or nowhere) - where a field with nothing
     * in it keeps it - so a field into which someone typed the very words of its hint, cursor
     * behind them, keeps its text.
     *
     * Others say neither: WhatsApp's and Telegram's message fields hand out "Message" and
     * "Nachricht" as their text, and the cursor behind it (Pixel 9a, 2026-11-26). The editor
     * behind the field's input connection never holds a placeholder, so [editorEmpty] - it
     * holds nothing at all, null when it cannot be asked - makes such a field empty. Only text
     * that could be the placeholder - no other hint named - is overruled: an editor that hands
     * out nothing (a terminal's) must not empty a field with real text and a hint of its own.
     */
    fun contents(
        text: CharSequence?,
        hint: CharSequence?,
        showingHint: Boolean,
        selectionStart: Int,
        selectionEnd: Int,
        editorEmpty: Boolean? = null,
    ): String {
        if (showingHint) return ""
        val shown = text?.toString().orEmpty()
        val placeholder = hint?.toString()
        if (editorEmpty == true && (placeholder.isNullOrEmpty() || shown == placeholder)) return ""
        val cursorAtStart = selectionStart <= 0 && selectionEnd <= 0
        return if (!placeholder.isNullOrEmpty() && shown == placeholder && cursorAtStart) "" else shown
    }

    /**
     * Whether a field's node hands out text its editor does not hold - for [contents]'
     * editorEmpty where no editor can be asked (below Android 13, a field found again without
     * focus). Android's TextView offers a cursor on its text (ACTION_SET_SELECTION,
     * [offersSelection]) and the places of its characters (the character-location extra data,
     * [offersCharacterLocation]) whenever it holds text, and a focused one with text has a
     * cursor. WhatsApp's empty message field hands out "Nachricht" with none of these and no
     * hint (Samsung A20e, Android 11, 2026-11-26); typed in, the same field names its hint,
     * the cursor and both offers. Every sign is needed: text the field holds must never be
     * written over. Only a plain EditText is judged so - a node of its own kind follows rules
     * of its own - and text other than a hint the node names is the field's.
     */
    fun placeholderAsText(
        className: CharSequence?,
        text: CharSequence?,
        hint: CharSequence?,
        selectionStart: Int,
        selectionEnd: Int,
        offersSelection: Boolean,
        offersCharacterLocation: Boolean,
    ): Boolean {
        val shown = text?.toString().orEmpty()
        if (shown.isEmpty() || className?.toString() !in PLAIN_EDIT_TEXTS) return false
        if (!hint.isNullOrEmpty() && hint.toString() != shown) return false
        return selectionStart < 0 && selectionEnd < 0 && !offersSelection && !offersCharacterLocation
    }

    /**
     * Writing the whole field back (ACTION_SET_TEXT) would flatten it: its text carries spans
     * someone would miss ([hasSpans]: links, mentions, formatting) that a plain string
     * replaces, or the node is not an EditText at all ([className], [PLAIN_EDIT_TEXTS]) - a
     * rich editor of its own, which may take the write as a new document. Such a field gets
     * the words pasted at the cursor instead, when the clipboard may be used
     * ([InsertionEngine]). An unknown class says nothing.
     */
    fun setTextFlattens(className: CharSequence?, hasSpans: Boolean): Boolean =
        hasSpans || (className != null && className.toString() !in PLAIN_EDIT_TEXTS)
}
