package app.mpvnova.player.lingo.translate.providers

/** Published builds need internet to translate: src/offline has the other variant, and app/lingo.gradle says why. */
internal object OfflineTranslation {
    const val IS_AVAILABLE = false

    fun create(): OfflineTranslator? = null
}
