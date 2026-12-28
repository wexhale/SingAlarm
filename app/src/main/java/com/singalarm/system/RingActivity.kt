package com.singalarm.system

import com.singalarm.ui.AppTheme
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.os.*
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import com.singalarm.R
import com.singalarm.audio.*
import com.singalarm.data.*
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlin.math.*

class RingActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrapContext(newBase))
    }
    companion object {
        private val sessionSettings = java.util.WeakHashMap<RingSound, SingingSettings>()
        fun preview(context: Context, alarm: Alarm, settingsBars: Boolean = false) = context.startActivity(Intent(context,RingActivity::class.java).putExtra("preview",alarm).putExtra("settingsBars",settingsBars))
        fun openActive(context: Context): Boolean {
            if(RingSessionBus.activeSession.value == null) return false
            context.startActivity(Intent(context,RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        }
    }
    private lateinit var settings: SingingSettings
    private lateinit var sound: RingSound
    private var preview = false
    private var session = ""
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var clock: TextView
    private lateinit var status: TextView
    private lateinit var total: TextView
    private lateinit var progress: ProgressBar
    private lateinit var ringingLayout: RingLayout
    private lateinit var wave: RingWaveView
    private val scope = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var template: MelodyTemplate? = null
    @Volatile private var generation = 0
    @Volatile private var challenge = false
    private val ui = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: CaptureLoop? = null
    private var dialog: Dialog? = null
    private val themePrefs by lazy { Prefs.dpSettings(this) }
    private lateinit var colors: AppTheme
    private val windowBackground = ColorDrawable()
    private var recolorDialog: ((AppTheme) -> Unit)? = null
    private val themeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == AppTheme.KEY) refreshTheme()
    }

    @Suppress("DEPRECATION")
    private fun refreshTheme() {
        colors = AppTheme.read(themePrefs)
        val decor = window.decorView
        windowBackground.color = colors.background
        window.statusBarColor = colors.background
        window.navigationBarColor = colors.background
        decor.windowInsetsController?.setSystemBarsAppearance(0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        if (::ringingLayout.isInitialized) ringingLayout.applyColors(colors)
        recolorDialog?.invoke(colors)
    }

    private var permissionSession: String? = null
    private var permissionCode = 13
    private var capturing = false
    private var started = false
    private var visible = false
    private var completed = false
    private var accumulated = 0L
    @Volatile private var recordTrial = false
    private var lastVoiceEndNs = 0L
    private fun showVoice(block: ShortArray, matched: Boolean? = null) {
        val rate = StreamingSingingMatcher.SAMPLE_RATE
        wave.updateVoice(block, rate, matched)
    }
    private val tick = object : Runnable {
        override fun run() {
            clock.text=LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            if (!preview) RingService.current?.takeIf { it.session == session }?.voiceSamples?.let { (endNs, block) ->
                if (endNs > lastVoiceEndNs) {
                    showVoice(block)
                    lastVoiceEndNs = endNs
                }
            }
            if (!preview && AlarmScheduler.invalid(this@RingActivity, sound.alarm))
                ringingLayout.snoozeView?.visibility = android.view.View.GONE
            val p=runCatching { sound.player?.currentPosition }.getOrNull()
            wave.updateMusic(p?.toLong(), template.takeIf { sound.original }, !completed)
            handler.postDelayed(this, 40)
        }
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        permissionSession = state?.getString("permissionSession")
        permissionCode = state?.getInt("permissionCode", 13) ?: 13
        refreshTheme()
        window.setBackgroundDrawable(windowBackground)
        @Suppress("DEPRECATION")
        val sample = (if (Build.VERSION.SDK_INT >= 33) intent.getSerializableExtra("preview", Alarm::class.java)
            else intent.getSerializableExtra("preview") as? Alarm)?.normalizeForRinging()
        preview = sample != null
        if (!preview) {
            onBackPressedDispatcher.addCallback(this) {
                // System Back leaves the active alarm session on screen.
            }
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val km = getSystemService(KeyguardManager::class.java)
            val pm = getSystemService(PowerManager::class.java)
            DiagnosticLog.record(
                this, DiagnosticLevel.INFO, "ring_ui", "on_create",
                mapOf(
                    "keyguardLocked" to km?.isKeyguardLocked,
                    "interactive" to pm?.isInteractive,
                    "action" to intent?.action.orEmpty()
                )
            )
        }
        if (sample != null) {
            if (RingSessionBus.activeSession.value != null) { finish(); return }
            sound = RingSound(this, sample)
            accumulated = state?.getLong("progress") ?: 0
            completed = state?.getBoolean("completed") == true
            if (!completed) sound.start()
            bind(state?.getBoolean("started") == true)
        }
        ui.launch {
            RingSessionBus.activityState.collect { ring ->
                val active = ring.active
                if (preview) {
                    if (active != null) {
                        stopCapture()
                        if (!completed) sound.release()
                        completed = true
                        finish()
                    }
                } else if (active == null) {
                    if (ring.shouldFinish { hasQueuedRing(index().all) }) finish()
                } else if (active.sessionId != session) {
                    val service = RingService.current?.takeIf { it.session == active.sessionId }
                    val output = service?.sound ?: return@collect
                    stopCapture()
                    dialog?.dismiss()
                    session = active.sessionId
                    if (permissionSession != session) permissionSession = null
                    sound = output
                    accumulated = active.accumulatedMs
                    completed = active.isCompleted
                    bind(false)
                    renderSession(active)
                } else {
                    renderSession(active)
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        if (intent.action == RESUME_QUEUED_RING) {
            intent.action = null
            try {
                startForegroundService(Intent(this, RingService::class.java))
            } catch (_: RuntimeException) {
                Toast.makeText(this, getString(R.string.ring_blocked_start_toast), Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun renderSession(active: ActiveRingSession) {
        accumulated = active.accumulatedMs
        ringingLayout.showCapture(active.singingStarted)
        val message = active.singingMessage.ifEmpty { sound.status }
        status.text = message
        ringingLayout.emphasizeForceClose(active.emphasizeForceClose)
        renderProgress()
    }

    private fun bind(resumeCapture: Boolean) {
        val service = RingService.current
        settings = sessionSettings.getOrPut(sound) { SingingSettings.read(Prefs.shared(this)::getInt) }
        template = null
        recordTrial = false
        started = resumeCapture
        val a=sound.alarm
        ringingLayout=RingLayout(this,colors,a,preview,{finish()},{if(a.singing) requestCapture() else end()},
            {askQuestion()},{recordTrial=it},if(preview)a.snoozeCount>0 else service?.canSnooze()==true,{
                if(preview) end(getString(R.string.ring_snooze_preview_ended))
                else if(RingService.current?.snooze(session)==true){completed=true;stopCapture()}
                else status.text=getString(R.string.ring_snooze_failed)
            })
        setContentView(ringingLayout)
        clock=ringingLayout.clock; status=ringingLayout.status; total=ringingLayout.total
        progress=ringingLayout.progress; wave=ringingLayout.wave
        if (visible && !completed) wave.start()
        renderProgress()
        status.text=sound.status
        val boundSound = sound
        val initialSongTitle = ringtoneDisplayName(this, a.ringUri, emptyList())
        ringingLayout.song.text = initialSongTitle
        if (needsCustomSongTitleLookup(a.ringUri) && StorageEnvironment.isUserUnlockedSafe(this)) {
            ui.launch {
                val resolved = withContext(Dispatchers.IO) {
                    val libraryTitle = runCatching {
                        Store.get(this@RingActivity).dao().track(a.ringUri)?.localizedName(this@RingActivity)
                    }.getOrNull()
                    val metadataTitle = if (libraryTitle.isNullOrBlank()) {
                        lockSongTitle(this@RingActivity, a.ringUri, initialSongTitle)
                    } else null
                    selectRingSongTitle(libraryTitle, metadataTitle, initialSongTitle)
                }
                if (!isDestroyed && !isFinishing && sound === boundSound) {
                    ringingLayout.song.text = resolved
                }
            }
        }
        if (a.ringUri != SILENT_RING_URI && (BuiltinRingtones.isBuiltinOrDefault(a.ringUri) || StorageEnvironment.isUserUnlockedSafe(this))) scope.execute {
            val loaded = runCatching {
                if (BuiltinRingtones.isBuiltinOrDefault(a.ringUri)) {
                    BuiltinRingtones.loadTemplate(this, a.ringUri)
                } else {
                    MelodyTemplate.load(if (preview) Prefs.template(this, a.ringUri) else sessionTemplate(this, session))
                }
            }.getOrNull()
            runOnUiThread {
                if (!isDestroyed && !isFinishing && sound === boundSound) {
                    template = loaded
                    if (started) capture()
                }
            }
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
        if (preview && completed) ringingLayout.showFinished(getString(R.string.ring_dismissed)){finish()}
    }
    override fun onNewIntent(i:Intent) { super.onNewIntent(i); setIntent(i); recreate() }
    private fun dp(n:Int)=(n*resources.displayMetrics.density).roundToInt()
    private fun renderProgress() {
        progress.progress=accumulated.toInt()
        total.text=if(sound.alarm.singing) getString(R.string.ring_effective_progress, accumulated/1000.0, sound.alarm.targetSeconds) else ""
    }
    private fun requestCapture() {
        if (completed || capturing || permissionSession != null) return
        if (!preview && RingSessionBus.activeSession.value?.sessionId != session) return
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            permissionSession = session
            permissionCode = if (permissionCode >= 65535) 13 else permissionCode + 1
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), permissionCode)
            return
        }
        started=true; capture()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<String>,results:IntArray) {
        super.onRequestPermissionsResult(code,permissions,results)
        if (code != permissionCode || permissionSession != session) return
        permissionSession = null
        if (completed || (!preview && RingSessionBus.activeSession.value?.sessionId != session)) return
        if(results.firstOrNull()==PackageManager.PERMISSION_GRANTED) { started=true; capture() }
        else {
            ringingLayout.emphasizeForceClose(true)
            status.text = if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO))
                getString(R.string.ring_mic_permanently_denied)
            else getString(R.string.ring_mic_not_granted)
        }
    }
    private fun capture() {
        if (capturing) return
        val ref = template
        val hasMicPerm = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!canCapture(visible, sound.alarm.singing, sound.alarm.ringUri == SILENT_RING_URI,
                started, ref != null && sound.original, completed, hasMicPerm) || ref == null) {
            if (visible && started && !completed) {
                if (!hasMicPerm) {
                    ringingLayout.emphasizeForceClose(true)
                    status.text = getString(R.string.ring_mic_not_granted)
                } else if (ref == null || !sound.original) {
                    ringingLayout.emphasizeForceClose(true)
                    status.text = getString(R.string.ring_no_melody_template)
                }
            }
            return
        }
        if (!preview) {
            started = false
            RingService.current?.startSinging(session, ref, settings)
            return
        }
        val base=accumulated
        val remaining=sound.alarm.targetSeconds*1000L-base
        if(remaining<=0) { end(); return }
        val token=++generation
        capturing=true; ringingLayout.showCapture(true); ringingLayout.emphasizeForceClose(false)
        val rate = StreamingSingingMatcher.SAMPLE_RATE
        val playback: PlaybackClock = sound
        val trial = if (preview && recordTrial) TrialCapture(this, rate, ref, settings, remaining) else null
        val audio = getSystemService(android.media.AudioManager::class.java)
        val scorer = RingScorer(playback, ref, settings, remaining, trial) {
            audio?.getStreamVolume(android.media.AudioManager.STREAM_ALARM) ?: -1
        }
        loop = CaptureLoop { Microphone(rate) }.also { captureLoop ->
            captureLoop.start({ block ->
                val rows = scorer.score(block, challenge)
                val unlocked = rows.any { it.unlocked }
                val row = rows.lastOrNull()
                runOnUiThread {
                    if(token==generation && !isFinishing && (preview || RingService.current?.session==session)) {
                        showVoice(block, row?.let { it.intervals.isNotEmpty() || it.valid })
                        if (row != null) {
                            status.text = row.feedback(this@RingActivity)
                            accumulated = base + row.totalMs
                            renderProgress()
                        }
                        if(unlocked) end(getString(R.string.ring_singing_complete_dismissed))
                    }
                }
                !unlocked
            }, { runOnUiThread {
                if(token==generation) {
                    capturing=false
                    ringingLayout.showCapture(false)
                    ringingLayout.emphasizeForceClose(true)
                    status.text=getString(R.string.ring_recording_interrupted)
                }
            } }, { trial?.close() })
        }
    }
    private fun askQuestion() {
        val problem = ForceCloseMathChallenge.next()
        val dangerColor = 0xFFFF8A80.toInt()
        val strokePx = maxOf(1, dp(1))
        val errorStrokePx = maxOf(2, (1.5f * resources.displayMetrics.density).roundToInt())
        fun card(rgb: Int, radius: Int, border: Int? = null, borderWidth: Int = strokePx) =
            android.graphics.drawable.GradientDrawable().apply {
                setColor(rgb)
                cornerRadius = dp(radius).toFloat()
                if (border != null) setStroke(borderWidth, border)
            }
        val dialog = Dialog(this)
        this.dialog = dialog
        val cardBackground = card(colors.card, 22, colors.border)
        val groupBackground = card(colors.background, 16)
        val fieldBackground = card(colors.card, 12, colors.border)
        val dividers = mutableListOf<View>()
        var hasError = false
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBackground
            clipToOutline = true
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        val headerIcon = RingIconView(this, RingVectorIcon.ALARM_OFF, dp(28).toFloat()).apply {
            contentDescription = getString(R.string.ring_force_close)
            iconColor = dangerColor
        }
        content.addView(headerIcon, LinearLayout.LayoutParams(dp(36), dp(36)).apply {
            bottomMargin = dp(14)
        })
        val equation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = groupBackground
            setPadding(dp(16), dp(18), dp(16), dp(18))
        }
        val question = TextView(this).apply {
            text = "${problem.a} × ${problem.b} ="
            textSize = 26f
            fontFeatureSettings = "tnum"
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
        }
        equation.addView(question)
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            isSingleLine = true
            gravity = Gravity.CENTER
            textSize = 24f
            fontFeatureSettings = "tnum"
            filters = arrayOf(android.text.InputFilter.LengthFilter(4))
            background = fieldBackground
            setPadding(dp(10), dp(8), dp(10), dp(8))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    if (hasError && !s.isNullOrEmpty()) {
                        hasError = false
                        fieldBackground.setStroke(strokePx, colors.border)
                    }
                }
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            })
        }
        equation.addView(input, LinearLayout.LayoutParams(dp(116), dp(48)).apply { leftMargin = dp(12) })
        content.addView(equation, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(content, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))

        fun submit() {
            if (input.text.toString().toIntOrNull() == problem.answer) {
                challenge = false
                dialog.dismiss()
                end()
            } else {
                hasError = true
                fieldBackground.setStroke(errorStrokePx, dangerColor)
                input.text.clear()
                input.requestFocus()
                val offset = dp(8).toFloat()
                android.animation.ObjectAnimator.ofFloat(
                    input, View.TRANSLATION_X, 0f, -offset, offset, -offset * 0.6f, offset * 0.6f, 0f
                ).apply { duration = 260L }.start()
            }
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else false
        }

        root.addView(View(this).also { dividers.add(it) }, LinearLayout.LayoutParams(-1, strokePx))
        val actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun iconAction(
            icon: RingVectorIcon,
            description: String,
            accent: Boolean,
            click: () -> Unit
        ): Pair<FrameLayout, RingIconView> {
            val iconView = RingIconView(this, icon, dp(26).toFloat())
            val slot = FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                contentDescription = description
                attachSmoothPress(
                    glowColor = { if (accent) colors.accent else colors.foreground },
                    maxGlowAlpha = if (accent) 46 else 31
                )
                setOnClickListener { click() }
                addView(iconView, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
            }
            return slot to iconView
        }
        val (cancelSlot, cancelIcon) = iconAction(RingVectorIcon.ALARM_CANCEL, getString(R.string.common_cancel), false) { dialog.dismiss() }
        val (confirmSlot, confirmIcon) = iconAction(RingVectorIcon.ALARM_CHECKED, getString(R.string.common_confirm), true) { submit() }
        actionBar.addView(cancelSlot, LinearLayout.LayoutParams(0, dp(54), 1f))
        actionBar.addView(View(this).also { dividers.add(it) }, LinearLayout.LayoutParams(strokePx, dp(54)))
        actionBar.addView(confirmSlot, LinearLayout.LayoutParams(0, dp(54), 1f))
        root.addView(actionBar, LinearLayout.LayoutParams(-1, dp(54)))

        dialog.setOnDismissListener { if (this.dialog === dialog) { if (!preview) RingService.current?.pauseChallenge(session, false); challenge = false; this.dialog = null; recolorDialog = null } }
        recolorDialog = { theme ->
            cardBackground.setColor(theme.card)
            cardBackground.setStroke(strokePx, theme.border)
            groupBackground.setColor(theme.background)
            fieldBackground.setColor(theme.card)
            fieldBackground.setStroke(if (hasError) errorStrokePx else strokePx, if (hasError) dangerColor else theme.border)
            headerIcon.iconColor = dangerColor
            question.setTextColor(theme.foreground)
            input.setTextColor(theme.foreground)
            input.setHintTextColor(theme.muted)
            cancelIcon.iconColor = theme.muted
            confirmIcon.iconColor = theme.accent
            dividers.forEach { it.setBackgroundColor(theme.border) }
        }
        recolorDialog?.invoke(colors)
        dialog.setContentView(root)
        if (!preview) RingService.current?.pauseChallenge(session, true)
        challenge = true
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels * .88f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
        input.requestFocus()
    }
    private fun end(message:String=getString(R.string.ring_dismissed)) {
        if(completed) return
        val endingSession = session
        val service = RingService.current
        if (!preview && (service?.session != endingSession || service.sound == null ||
                RingSessionBus.activeSession.value?.sessionId != endingSession)) return
        val notifyDismissal = !preview && !sound.alarm.singing
        completed=true
        if (::wave.isInitialized) wave.stop()
        stopCapture()
        if(preview) {
            handler.removeCallbacks(tick); sound.release(); ringingLayout.showFinished(message){finish()}
        } else {
            service?.finishSession(endingSession)
            if (notifyDismissal && service?.session != endingSession &&
                RingSessionBus.activeSession.value?.sessionId != endingSession) {
                Toast.makeText(applicationContext, getString(R.string.ring_dismissed), Toast.LENGTH_SHORT).show()
            }
            if (RingSessionBus.activeSession.value == null) finish()
        }
    }
    override fun onStart() {
        super.onStart()
        themePrefs.registerOnSharedPreferenceChangeListener(themeListener)
        refreshTheme()
        visible=true
        if (!preview) {
            DiagnosticLog.record(this, DiagnosticLevel.INFO, "ring_ui", "on_start", mapOf("session" to session))
        }
        if(::wave.isInitialized && !completed) wave.start()
        if(::sound.isInitialized && started) capture()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!preview) {
            DiagnosticLog.record(this, DiagnosticLevel.INFO, "ring_ui", "window_focus", mapOf("hasFocus" to hasFocus))
        }
    }
    private fun stopCapture() {
        generation++
        loop?.requestStop()
        loop = null
        capturing = false
        if (::ringingLayout.isInitialized) ringingLayout.showCapture(false)
    }
    override fun onStop() {
        themePrefs.unregisterOnSharedPreferenceChangeListener(themeListener)
        visible=false
        if(::wave.isInitialized) wave.stop()
        if (preview) {
            stopCapture()
            AudioCaptureCoordinator.awaitRelease(300L)
        } else started = false
        if(preview && !isChangingConfigurations && !isFinishing) finish()
        if (!preview) {
            DiagnosticLog.record(
                this, DiagnosticLevel.INFO, "ring_ui", "on_stop",
                mapOf("isFinishing" to isFinishing, "isChangingConfig" to isChangingConfigurations)
            )
        }
        super.onStop()
    }
    override fun onSaveInstanceState(out:Bundle) {
        out.putString("permissionSession", permissionSession)
        out.putInt("permissionCode", permissionCode)
        out.putString("session", session)
        out.putBoolean("completed", completed)
        out.putLong("progress",accumulated); out.putBoolean("started",started); super.onSaveInstanceState(out)
    }
    override fun onDestroy() {
        if(::wave.isInitialized) wave.stop()
        dialog?.dismiss()
        ui.cancel(); handler.removeCallbacks(tick); stopCapture(); scope.shutdownNow()
        if(preview && !completed && ::sound.isInitialized) sound.release()
        super.onDestroy()
    }
}
