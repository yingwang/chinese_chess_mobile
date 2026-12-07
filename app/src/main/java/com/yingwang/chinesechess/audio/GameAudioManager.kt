package com.yingwang.chinesechess.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.media.ToneGenerator
import android.os.Build
import com.yingwang.chinesechess.R
import com.yingwang.chinesechess.ui.EndingMood

/**
 * The one audio object in the app: move and capture samples, a tone for check, the end of a
 * game's brush and guqin samples, and the looping guqin. MainActivity owns it and hands it to
 * GameController, so the controller no longer keeps a second SoundPool of the same two samples.
 *
 * The end of a game's samples are sound effects like the moves: silent when muted, at the same
 * volume, and never asking for the audio focus, so they neither pause nor duck the music.
 *
 * The guqin holds audio focus while it plays, and does not start at all while other music is
 * already playing. It used to start without asking, and played on over whatever music or
 * podcast was already going, through calls and navigation prompts, and out of the speaker when
 * headphones were pulled.
 */
class GameAudioManager(private val context: Context) {

    private var soundPool: SoundPool? = null
    private var toneGenerator: ToneGenerator? = null
    private var backgroundMusicPlayer: MediaPlayer? = null

    private var moveSoundId = 0
    private var captureSoundId = 0
    private var brushSoundId = 0
    private var resultSoundIds: Map<EndingMood, Int> = emptyMap()
    /** The samples the pool has loaded without error; the pool calls back on the main thread, which plays them. */
    private val loadedSamples = HashSet<Int>()

    private var isSoundEnabled = true
    private var isMusicEnabled = true

    private var musicVolume = 0.3f
    private var soundVolume = 0.7f

    private val systemAudio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val musicAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    /** The app wants the music now: started (in the foreground, not muted) and not paused since. */
    private var musicWanted = false
    /** The music is paused only while another app has the focus for a moment (a call, a prompt). */
    private var pausedForFocus = false
    private var hasFocus = false
    private var focusRequest: AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { onFocusChange(it) }

    /** Headphones pulled or a Bluetooth headset gone: stop rather than carry on out of the speaker. */
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pauseBackgroundMusic()
        }
    }
    private var noisyRegistered = false

    init {
        initializeSoundPool()
        initializeBackgroundMusic()
        toneGenerator = try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 50)
        } catch (_: Exception) {
            null
        }
    }

    private fun initializeSoundPool() {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        soundPool = SoundPool.Builder()
            .setMaxStreams(5)
            .setAudioAttributes(audioAttributes)
            .build()
            .apply { setOnLoadCompleteListener { _, sampleId, status -> if (status == 0) loadedSamples += sampleId } }

        moveSoundId = soundPool?.load(context, R.raw.move_piece, 1) ?: 0
        captureSoundId = soundPool?.load(context, R.raw.capture_piece, 1) ?: 0
        brushSoundId = soundPool?.load(context, R.raw.ending_brush, 1) ?: 0
        resultSoundIds = EndingMood.entries.associateWith { soundPool?.load(context, resultSample(it), 1) ?: 0 }
    }

    private fun initializeBackgroundMusic() {
        try {
            // Created with the same game usage the focus is asked for, so the system treats the
            // player and the request alike (ducking it, for one). A session id that could not be
            // had is passed as 0, as MediaPlayer.create(context, resid) itself does.
            backgroundMusicPlayer = MediaPlayer.create(
                context, R.raw.background_music, musicAttributes,
                systemAudio.generateAudioSessionId().coerceAtLeast(0)
            )
            backgroundMusicPlayer?.apply {
                isLooping = true
                setVolume(musicVolume, musicVolume)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun playMoveSound() {
        if (!isSoundEnabled) return
        if (moveSoundId != 0) soundPool?.play(moveSoundId, soundVolume, soundVolume, 1, 0, 1f)
        else toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 80)
    }

    fun playCaptureSound() {
        if (!isSoundEnabled) return
        if (captureSoundId != 0) soundPool?.play(captureSoundId, soundVolume, soundVolume, 1, 0, 1f)
        else toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 100)
    }

    /** No sample shipped for check; a short alert tone stands in. */
    fun playCheckSound() {
        if (!isSoundEnabled) return
        toneGenerator?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 150)
    }

    /** A loaded brush across xuan paper, as the stroke for a mate's name sweeps in (EndingOverlay). */
    fun playEndingBrush() = playEndingSample(brushSoundId)

    /**
     * The guqin for a game won, lost or drawn, [mood] being the one that picks the end of the
     * game's sky: as that sky begins to open, or for a resignation, which shows none.
     */
    fun playEndingResult(mood: EndingMood) = playEndingSample(resultSoundIds[mood] ?: 0)

    /** No tone stands in for a sample that could not be loaded: the end of a game is then silent. */
    private fun playEndingSample(id: Int) {
        if (!isSoundEnabled || id == 0 || id !in loadedSamples) return
        soundPool?.play(id, soundVolume, soundVolume, 1, 0, 1f)
    }

    /** Starts the guqin if it is not muted, no other music is playing and the audio focus is granted. */
    fun startBackgroundMusic() {
        val player = backgroundMusicPlayer ?: return
        if (!isMusicEnabled) return
        musicWanted = true
        // Paused for a call or a prompt: it comes back when the focus does, not before.
        if (pausedForFocus || player.isPlaying) return
        // Something else is already playing (Spotify, a podcast): leave it alone and stay quiet.
        // Asking for AUDIOFOCUS_GAIN here would make the system stop it on every open and resume.
        // Move sounds still play.
        if (systemAudio.isMusicActive) return
        if (!requestFocus()) return
        registerNoisy()
        player.setVolume(musicVolume, musicVolume)
        player.start()
    }

    /** Pauses the guqin and gives the focus back; called when the app leaves the screen or is muted. */
    fun pauseBackgroundMusic() {
        musicWanted = false
        pausedForFocus = false
        if (backgroundMusicPlayer?.isPlaying == true) {
            backgroundMusicPlayer?.pause()
        }
        unregisterNoisy()
        abandonFocus()
    }

    private fun onFocusChange(change: Int) {
        val player = backgroundMusicPlayer ?: return
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                player.setVolume(musicVolume, musicVolume)
                if (pausedForFocus) {
                    pausedForFocus = false
                    // Only if it is still wanted and not muted meanwhile.
                    if (musicWanted && isMusicEnabled) player.start()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (player.isPlaying) {
                    player.pause()
                    pausedForFocus = true
                }
            }
            // Older systems leave the ducking to the app; from Android 8 the system does it.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                player.setVolume(musicVolume * DUCK_FACTOR, musicVolume * DUCK_FACTOR)
            // Another app is playing for good: stop until the game is opened again.
            AudioManager.AUDIOFOCUS_LOSS -> pauseBackgroundMusic()
        }
    }

    private fun requestFocus(): Boolean {
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(musicAttributes)
                .setOnAudioFocusChangeListener(focusListener)
                .build()
                .also { focusRequest = it }
            systemAudio.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            systemAudio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasFocus
    }

    private fun abandonFocus() {
        if (!hasFocus) return
        hasFocus = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { systemAudio.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            systemAudio.abandonAudioFocus(focusListener)
        }
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        // A protected system broadcast, so no exported flag is needed for it.
        context.applicationContext.registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        noisyRegistered = true
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        noisyRegistered = false
        try {
            context.applicationContext.unregisterReceiver(noisyReceiver)
        } catch (_: IllegalArgumentException) {}
    }

    fun setMuted(muted: Boolean) {
        isSoundEnabled = !muted
        isMusicEnabled = !muted
        if (muted) pauseBackgroundMusic() else startBackgroundMusic()
    }

    fun isMuted(): Boolean = !isSoundEnabled

    fun release() {
        pauseBackgroundMusic()
        soundPool?.release()
        soundPool = null
        toneGenerator?.release()
        toneGenerator = null
        backgroundMusicPlayer?.release()
        backgroundMusicPlayer = null
    }

    companion object {
        /** Volume, as a share of the usual, while another app speaks over the music. */
        private const val DUCK_FACTOR = 0.3f

        /** The sample for the end of a game won, lost or drawn. */
        internal fun resultSample(mood: EndingMood): Int = when (mood) {
            EndingMood.WIN -> R.raw.ending_win
            EndingMood.LOSS -> R.raw.ending_loss
            EndingMood.DRAW -> R.raw.ending_draw
        }
    }
}
