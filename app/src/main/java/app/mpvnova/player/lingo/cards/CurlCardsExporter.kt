package app.mpvnova.player.lingo.cards

import android.content.Context
import app.mpvnova.player.lingo.anki.CardExporter
import app.mpvnova.player.lingo.anki.Destination
import app.mpvnova.player.lingo.anki.ExportResult
import app.mpvnova.player.lingo.anki.MediaTags
import app.mpvnova.player.lingo.anki.PronunciationAudio
import app.mpvnova.player.lingo.settings.LingoSettings
import app.mpvnova.player.lingo.store.SavedTerm
import app.mpvnova.player.lingo.transcribe.Transcribers
import app.mpvnova.player.lingo.translate.LanguagePair
import org.json.JSONArray
import org.json.JSONObject

/** Sends saved words to Curl Cards, the server behind the Telegram app. */
class CurlCardsExporter(
    context: Context,
    private val settings: LingoSettings,
    private val account: CurlCardsAccount,
) : CardExporter {

    override val destination = Destination.CARDS

    private val audio = PronunciationAudio.cached(context.applicationContext)

    override fun export(term: SavedTerm): ExportResult {
        val connection = account.connection ?: return ExportResult.Disabled
        return try {
            val recordings = if (settings.ankiAudio) audio.fetch(term.term, term.sourceLanguage) else emptyList()
            val id = CurlCardsApi(connection.url, connection.token)
                .addCard(cardJson(term), recordings.map { CardAudio(it.label, it.file) })
            ExportResult.Added(id, connection.bot)
        } catch (e: CurlCardsException) {
            when (e.kind) {
                CurlCardsException.Kind.OFFLINE -> ExportResult.Offline
                CurlCardsException.Kind.UNAUTHORIZED -> ExportResult.NoPermission
                CurlCardsException.Kind.REJECTED -> ExportResult.Failed(e.message.orEmpty())
            }
        }
    }

    companion object {
        /** The card as the server's parseCard (cards/server/src/cards.ts) reads it. */
        fun cardJson(term: SavedTerm): JSONObject {
            val media = MediaTags.parse(term.mediaTitle)
            val pair = LanguagePair(term.sourceLanguage, term.targetLanguage)
            return JSONObject().apply {
                put("sourceLanguage", term.sourceLanguage)
                put("targetLanguage", term.targetLanguage)
                put("term", term.term)
                put("selection", term.selection)
                put("translation", term.translation)
                put("senses", JSONArray(term.senses.map { sense ->
                    JSONObject().put("partOfSpeech", sense.partOfSpeech).put("terms", JSONArray(sense.terms))
                }))
                put("forms", JSONArray(term.forms.orEmpty()))
                putOpt("pronunciation", term.pronunciation)
                putOpt("transcription", Transcribers.native(term.pronunciation, pair))
                put("sentence", term.sentence)
                putOpt("sentenceTranslation", term.sentenceTranslation)
                putOpt("mediaTitle", term.mediaTitle)
                putOpt("mediaShow", media?.title)
                putOpt("mediaEpisode", media?.episode)
                putOpt("mediaPositionMs", term.mediaPositionMs)
                put("savedAt", term.createdAt)
            }
        }
    }
}
