package ai.muse.gadgeteverywhere

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.text.format.DateFormat
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import org.json.JSONObject
import java.util.Locale
import ai.muse.gadgeteverywhere.Ui.dp

/**
 * Echo fork home screen: big clock, one talk button, reply underneath.
 * Tap to talk; recognition uses the online engine (the on-device default
 * fails with error 12 where no offline language pack is installed), the
 * transcript sends itself when recognition ends, and the reply is shown
 * here and read aloud with the device TTS. Everything else stays in
 * [ControlActivity], one tap away.
 */
class EchoActivity : Activity(), RecognitionListener, TextToSpeech.OnInitListener {
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private lateinit var connection: TextView
    private lateinit var status: TextView
    private lateinit var transcript: TextView
    private lateinit var reply: TextView
    private lateinit var talk: Button
    private lateinit var soundButton: Button
    private var listening = false
    private var sending = false
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() { updateConnection(); handler.postDelayed(this, 1000) }
    }
    private val prefs by lazy { getSharedPreferences("echo", MODE_PRIVATE) }
    private var speakReply: Boolean
        get() = prefs.getBoolean("speak_reply", true)
        set(value) { prefs.edit().putBoolean("speak_reply", value).apply() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        WakeWord.openedFromNotice(this, intent)
        Alarms.restore(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        tts = TextToSpeech(this, this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.bg))
            setPadding(dp(32), dp(20), dp(32), dp(24))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        connection = Ui.bodyText(this, 14f).apply {
            setTextColor(getColor(R.color.ink_dim))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        top.addView(connection)
        soundButton = Ui.secondaryButton(this, "").apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = 0; marginEnd = dp(8) }
            setOnClickListener {
                speakReply = !speakReply
                if (!speakReply) tts?.stop()
                updateSoundButton()
            }
        }
        top.addView(soundButton)
        top.addView(Ui.secondaryButton(this, getString(R.string.echo_settings)).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = 0 }
            setOnClickListener { startActivity(Intent(this@EchoActivity, ControlActivity::class.java)) }
        })
        root.addView(top)

        root.addView(TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "h:mm"
            textSize = 96f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(getColor(R.color.ink))
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, dp(12), 0, 0)
        })
        root.addView(TextClock(this).apply {
            val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd")
            format24Hour = pattern
            format12Hour = pattern
            textSize = 20f
            setTextColor(getColor(R.color.ink_dim))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(8))
        })

        status = Ui.bodyText(this, 16f).apply {
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.accent))
            text = getString(R.string.echo_ready)
        }
        root.addView(status)

        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        transcript = Ui.bodyText(this, 18f).apply {
            setTextColor(getColor(R.color.ink_dim))
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }
        texts.addView(transcript)
        reply = Ui.bodyText(this, 24f).apply {
            setTextColor(getColor(R.color.ink))
            gravity = Gravity.CENTER
        }
        texts.addView(reply)
        root.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(texts)
        }, LinearLayout.LayoutParams(-1, 0, 1f))

        talk = Ui.primaryButton(this, getString(R.string.echo_talk)).apply {
            textSize = 24f
            minHeight = dp(96)
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            setOnClickListener { if (listening) recognizer?.stopListening() else startListening() }
        }
        root.addView(talk)

        setContentView(android.widget.FrameLayout(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(getColor(R.color.bg))
            addView(root, android.widget.FrameLayout.LayoutParams(-1, -1))
        })
        updateSoundButton()
        updateConnection()
    }

    private fun updateSoundButton() {
        soundButton.text = getString(if (speakReply) R.string.echo_sound_on else R.string.echo_sound_off)
    }

    private fun updateConnection() {
        val state = DeviceBridge.current?.connection?.optString("state") ?: GadgetService.lastState
        val label = getString(GadgetService.stateLabel(state))
        if (connection.text.toString() != label) connection.text = label
        connection.setTextColor(getColor(when (state) {
            "connected" -> R.color.ok; "error" -> R.color.bad; else -> R.color.ink_dim
        }))
    }

    private fun startListening() {
        if (listening || sending) return
        if (CallSession.isActive()) { status.setText(R.string.voice_in_call); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        if (!Hardware.recognizerAvailable(this)) { status.setText(R.string.voice_unavailable); return }
        tts?.stop()
        status.setText(R.string.echo_starting)
        WakeWord.pause(WakeWord.SPEECH_SCREEN) { free ->
            if (listening) return@pause
            if (free) recognize() else status.setText(R.string.chat_voice_mic_failed)
            if (!listening) WakeWord.resume(WakeWord.SPEECH_SCREEN)
        }
    }

    private fun recognize() {
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(this)
            recognizer?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                // Online on purpose: the on-device default is error 12 without an offline pack.
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
            listening = true
            talk.text = getString(R.string.echo_listening)
            status.setText(R.string.voice_recording)
        } catch (_: Exception) { status.setText(R.string.voice_unavailable) }
    }

    private fun ended() {
        listening = false
        talk.text = getString(R.string.echo_talk)
        WakeWord.resume(WakeWord.SPEECH_SCREEN)
    }

    private fun send(text: String) {
        sending = true
        talk.isEnabled = false
        status.setText(R.string.chat_answering)
        reply.text = ""
        DeviceBridge.current?.emit("voice.text", JSONObject().put("text", text.take(1000)))
        ChatClient.send(this, text, null, null) { result ->
            sending = false
            talk.isEnabled = true
            if (isDestroyed) return@send
            if (result.optBoolean("ok")) {
                val answer = ChatClient.replyText(result).ifBlank { getString(R.string.chat_no_reply) }
                reply.text = answer
                status.text = getString(R.string.echo_ready)
                speak(answer)
            } else {
                status.text = getString(R.string.chat_failed,
                    ErrorText.safe(this, result.optString("error", getString(R.string.err_no_detail))))
            }
        }
    }

    private fun speak(text: String) {
        if (!speakReply || !ttsReady) return
        // Read the words, not the markdown around them.
        val plain = text.replace(Regex("[*#`>_~]"), "").replace(Regex("\\[(.*?)]\\(.*?\\)"), "$1")
        tts?.speak(plain, TextToSpeech.QUEUE_FLUSH, null, "echo-reply")
    }

    override fun onInit(statusCode: Int) {
        if (statusCode != TextToSpeech.SUCCESS) return
        val result = tts?.setLanguage(Locale.TAIWAN)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale.getDefault())
        }
        ttsReady = true
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 1 && results.firstOrNull() == PackageManager.PERMISSION_GRANTED) startListening()
        else status.setText(R.string.voice_permission)
    }

    override fun onResults(results: Bundle) {
        ended()
        val text = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
        transcript.text = text
        if (text.isEmpty()) status.setText(R.string.echo_no_speech) else send(text)
    }

    override fun onPartialResults(results: Bundle) {
        transcript.text = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
    }

    override fun onError(error: Int) {
        ended()
        status.text = if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            getString(R.string.echo_no_speech) else getString(R.string.voice_error, error)
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rms: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onEvent(type: Int, params: Bundle?) {}

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
        if (Ringer.ringing.isNotEmpty()) startActivity(AlarmActivity.intent(this))
        else if (IncomingCall.ringing != null) startActivity(IncomingCallActivity.intent(this))
    }

    override fun onPause() { handler.removeCallbacks(refresh); super.onPause() }
    override fun onStop() { recognizer?.cancel(); if (listening) ended(); super.onStop() }
    override fun onDestroy() { recognizer?.destroy(); tts?.shutdown(); super.onDestroy() }
}
