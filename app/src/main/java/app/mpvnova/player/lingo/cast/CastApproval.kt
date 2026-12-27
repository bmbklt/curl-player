package app.mpvnova.player.lingo.cast

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.mpvnova.player.AppearanceTheme
import app.mpvnova.player.R
import app.mpvnova.player.UiScale
import app.mpvnova.player.databinding.DialogSettingsConfirmationBinding
import app.mpvnova.player.preferences.styleAsTvPanel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Asks the viewer whether a phone the TV doesn't know yet may play videos here. */
internal object CastApproval {
    private const val ANSWER_SECONDS = 60L

    /** After a "no", nobody can put the question back on the screen right away. */
    private const val QUIET_MS = 30_000L

    class Question(val phone: String, val title: String?) {
        private val answered = CountDownLatch(1)

        @Volatile
        private var allowed = false

        /** Set by the screen that shows the question. */
        @Volatile
        var close: () -> Unit = {}

        fun answer(allow: Boolean) {
            allowed = allow
            answered.countDown()
        }

        /** Null if nobody answered. */
        fun await(): Boolean? = if (answered.await(ANSWER_SECONDS, TimeUnit.SECONDS)) allowed else null
    }

    private val current = AtomicReference<Question?>()

    @Volatile
    private var quietUntil = 0L

    val question: Question? get() = current.get()

    /** Null if allowed, else what to tell the phone. Blocks until the viewer answers. */
    fun ask(context: Context, phone: String, title: String?): CastReply? {
        val question = Question(phone, title)
        return when {
            SystemClock.elapsedRealtime() < quietUntil -> CastReply.DENIED
            !CastReceiver.canOpenScreens -> CastReply.NOT_OPEN
            !current.compareAndSet(null, question) -> CastReply.BUSY
            else -> try {
                CastPlayback.wakeScreen(context)
                context.startActivity(
                    Intent(context, CastApprovalActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                when (question.await()) {
                    true -> null
                    false -> CastReply.DENIED.also { quietUntil = SystemClock.elapsedRealtime() + QUIET_MS }
                    null -> CastReply.NO_ANSWER
                }
            } finally {
                current.set(null)
                Handler(Looper.getMainLooper()).post { question.close() }
            }
        }
    }
}

/** The question of [CastApproval] on top of whatever the TV shows. */
internal class CastApprovalActivity : Activity() {
    private var dialog: AlertDialog? = null

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(UiScale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app's colours; without them the selected button looks like the other one.
        AppearanceTheme.applyPlayer(this)
        setTheme(R.style.PlayerTranslucentOverlay)
        super.onCreate(savedInstanceState)
        val question = CastApproval.question
        if (question == null) {
            finish()
            return
        }
        question.close = ::finish
        val binding = DialogSettingsConfirmationBinding.inflate(layoutInflater)
        binding.confirmationTitle.text = getString(R.string.lingo_cast_allow_title, question.phone)
        binding.confirmationMessage.text =
            listOfNotNull(question.title, getString(R.string.lingo_cast_allow_message)).joinToString("\n\n")
        binding.confirmationCancelBtn.setText(R.string.lingo_cast_deny)
        binding.confirmationConfirmBtn.setText(R.string.lingo_cast_allow)
        val shown = AlertDialog.Builder(this).setView(binding.root).create()
        binding.confirmationCancelBtn.setOnClickListener { shown.dismiss() }
        binding.confirmationConfirmBtn.setOnClickListener {
            question.answer(true)
            shown.dismiss()
        }
        // Anything but "Allow" is a no, Back included; after an answer this changes nothing.
        shown.setOnDismissListener {
            if (!isChangingConfigurations) question.answer(false)
            finish()
        }
        dialog = shown
        shown.show()
        shown.styleAsTvPanel()
        // Whoever is pressing OK in a film right now must not allow a stranger by accident.
        binding.confirmationCancelBtn.requestFocus()
    }

    override fun onDestroy() {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        super.onDestroy()
    }
}
