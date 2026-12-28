package app.mpvnova.player.lingo.translate.providers

/** This build translates without internet. For private use only, see `lingo.offlineTranslation` in app/lingo.gradle. */
internal object OfflineTranslation {
    const val IS_AVAILABLE = true

    fun create(): OfflineTranslator? = MlKitTranslator()
}
