package app.mpvnova.player.lingo.anki

import app.mpvnova.player.lingo.store.SavedTerm
import java.util.Locale

/**
 * The Anki note type the fork creates and how a [SavedTerm] fills it. Plain Kotlin so it can
 * be unit tested; [AnkiDroidExporter] does the provider calls.
 *
 * Changing the fields means a new note type: bump the version in [MODEL_NAME], since cards
 * made with an older type stay as they are.
 */
object AnkiNote {
    const val MODEL_NAME = "mpvNova Lingo v1"
    const val CARD_NAME = "Recognition"
    const val DECK_PARENT = "Lingo"

    val FIELDS = listOf(
        "Term", "Translation", "Meanings", "Forms", "Pronunciation",
        "Sentence", "SentenceTranslation", "Source", "Languages",
    )

    const val FRONT = """<div class="term">{{Term}}</div>
<div class="sentence">{{Sentence}}</div>"""

    const val BACK = """{{FrontSide}}
<hr id="answer">
{{#Pronunciation}}<div class="pron">[{{Pronunciation}}]</div>{{/Pronunciation}}
<div class="translation">{{Translation}}</div>
{{#Forms}}<div class="forms">{{Forms}}</div>{{/Forms}}
{{#Meanings}}<div class="meanings">{{Meanings}}</div>{{/Meanings}}
{{#SentenceTranslation}}<div class="sentence-tr">{{SentenceTranslation}}</div>{{/SentenceTranslation}}
{{#Source}}<div class="source">{{Source}}</div>{{/Source}}"""

    // No card colours: AnkiDroid's day and night themes stay in charge.
    const val CSS = """.card { font-family: sans-serif; font-size: 20px; text-align: center; }
.term { font-size: 32px; font-weight: bold; }
.sentence { margin-top: 12px; font-style: italic; }
.sentence b, .forms { color: #d08a00; }
.pron, .meanings i, .source { color: #888; }
.translation { font-size: 26px; margin-top: 6px; }
.forms { margin-top: 6px; }
.meanings { margin-top: 10px; display: inline-block; text-align: left; }
.sentence-tr { margin-top: 12px; opacity: 0.75; }
.source { margin-top: 16px; font-size: 14px; }"""

    private const val MAX_SENSES = 4
    private const val MAX_TERMS = 6
    private const val MS_PER_SECOND = 1000L
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3600L

    /** One deck per subtitle language under [parent], e.g. "Lingo::English", "Lingo::French". */
    fun deckName(sourceLanguage: String, parent: String = DECK_PARENT): String {
        val name = Locale.forLanguageTag(sourceLanguage).getDisplayLanguage(Locale.ENGLISH)
            .takeIf { it.isNotBlank() && !it.equals(sourceLanguage, ignoreCase = true) }
            ?.replaceFirstChar { it.titlecase(Locale.ENGLISH) }
            ?: sourceLanguage
        return "$parent::$name"
    }

    fun tags(term: SavedTerm, parent: String = DECK_PARENT): Set<String> =
        setOf("mpvNova_Lingo", "$parent::${term.sourceLanguage}-${term.targetLanguage}")

    /** Field values in [FIELDS] order, as HTML. */
    fun fields(term: SavedTerm): List<String> = listOf(
        escape(term.term),
        escape(term.translation),
        term.senses.take(MAX_SENSES).joinToString("<br>") { sense ->
            "<i>${escape(sense.partOfSpeech)}</i> ${escape(sense.terms.take(MAX_TERMS).joinToString(", "))}"
        },
        term.forms?.joinToString(" · ")?.let(::escape).orEmpty(),
        term.pronunciation?.let(::escape).orEmpty(),
        highlight(term.sentence, term.selection),
        term.sentenceTranslation?.let(::escape).orEmpty(),
        listOfNotNull(term.mediaTitle, term.mediaPositionMs?.let(::formatPosition)).joinToString(" · ").let(::escape),
        "${term.sourceLanguage} → ${term.targetLanguage}",
    )

    /** Anki's field separator. */
    fun joinFields(fields: List<String>): String = fields.joinToString("\u001f")

    /** Anki tags are space separated, so spaces inside a tag become underscores. */
    fun joinTags(tags: Set<String>): String = tags.joinToString(" ") { it.trim().replace(Regex("\\s+"), "_") }

    /** The sentence as HTML with the picked word or phrase in bold. */
    fun highlight(sentence: String, selection: String): String {
        val start = sentence.indexOf(selection, ignoreCase = true)
        if (selection.isBlank() || start < 0) return escape(sentence)
        val end = start + selection.length
        return escape(sentence.substring(0, start)) + "<b>" + escape(sentence.substring(start, end)) + "</b>" +
            escape(sentence.substring(end))
    }

    fun formatPosition(ms: Long): String {
        val total = ms / MS_PER_SECOND
        val h = total / SECONDS_PER_HOUR
        val m = total % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
        val s = total % SECONDS_PER_MINUTE
        return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, s) else "%d:%02d".format(Locale.ROOT, m, s)
    }

    fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
