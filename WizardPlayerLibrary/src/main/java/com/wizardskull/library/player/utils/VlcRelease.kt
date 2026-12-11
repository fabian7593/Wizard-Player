package com.wizardskull.library.player.utils

import android.os.Handler
import android.os.Looper
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.MediaPlayer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Releasing a LibVLC player so that none of its callbacks can reach it afterwards (2026-10-24).
 *
 * LibVLC 3.7.2 registers an AudioDeviceCallback when it plays (MediaPlayer.registerAudioPlug), on
 * the main looper. Android queues each call there (an HDMI or Bluetooth output going away: the TV
 * turned off), and unregistering does not take back one already queued; LibVLC unregisters only
 * inside release(), right before freeing the native player. A call queued just before ran right
 * after, on a released player: IllegalStateException "can't get VLCObject instance" on the main
 * thread (Crashlytics, Fire TV with Android 11), with nothing of the app's on the stack.
 *
 * So, on the player's own thread (never the main one): stop it, unregister its audio callback
 * (setAudioOutputDevice: "the user chose a device", LibVLC's public way to stop following plugs),
 * let the main looper run what Android had queued before that, and only then release it, and its
 * LibVLC after it. Each one only if still alive (VLC's own release also ignores a second call).
 * The callers drop the player's listener and views before, as they did.
 */
object VlcRelease {

    /** A device of android_audiotrack, LibVLC's default output; a stopped player plays nothing. */
    private const val STOPPED_PLAYER_DEVICE = "stereo"

    /** At most this long waiting for the main thread (it could be waiting on the player's thread). */
    private const val MAIN_LOOPER_TIMEOUT_MS = 1_000L

    /**
     * The whole sequence for [player] and then [libVLC]; call it on the thread that runs the
     * player, never the main one (it waits for the main looper).
     */
    fun release(player: MediaPlayer?, libVLC: LibVLC?) {
        if (player != null && !player.isReleased) {
            runCatching { player.stop() }
            unplugAudio(player)
            awaitMainLooper()
            if (!player.isReleased) player.release()
        }
        if (libVLC != null && !libVLC.isReleased) libVLC.release()
    }

    /** Unregisters [player]'s audio-device callback: no new call is queued for it from here on. */
    fun unplugAudio(player: MediaPlayer) {
        runCatching { player.setAudioOutputDevice(STOPPED_PLAYER_DEVICE) }
    }

    /**
     * Waits until the main looper ran everything queued before this call (true), or [timeoutMs]
     * passed (false). On the main thread there is nothing to wait for.
     */
    fun awaitMainLooper(timeoutMs: Long = MAIN_LOOPER_TIMEOUT_MS): Boolean {
        val main = Looper.getMainLooper()
        if (main.thread === Thread.currentThread()) return true
        val done = CountDownLatch(1)
        Handler(main).post { done.countDown() }
        return try {
            done.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }
}
