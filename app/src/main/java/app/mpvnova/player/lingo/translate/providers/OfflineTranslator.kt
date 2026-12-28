package app.mpvnova.player.lingo.translate.providers

import app.mpvnova.player.lingo.translate.LanguagePair
import app.mpvnova.player.lingo.translate.Translator

/** Translates on the device, with models downloaded per language. */
internal interface OfflineTranslator : Translator {

    /** Starts downloading the models for [pair] in the background (no-op if present). */
    fun prefetch(pair: LanguagePair)

    fun close()
}
