package dev.fischmacro

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import kotlin.math.abs

/** Foreground service: captures the screen and runs the cast -> shake -> reel loop. */
class MacroService : Service() {

    @Volatile private var running = false
    /** Toggled by the floating overlay button. */
    @Volatile var paused = false
    /** Started from the app and not yet resumed with ▶: waiting, not a user pause. */
    @Volatile var armed = false
    /** Paused because the ⚙ panel is open - always a light pause (never stops recording). */
    @Volatile var pausedForSettings = false
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (running) return START_NOT_STICKY

        goForeground()

        val code = intent?.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED) ?: return START_NOT_STICKY
        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>(EXTRA_DATA) ?: return START_NOT_STICKY
        startCapture(code, data)

        // Allowed from the app: hold the recording, paused, until ▶ is tapped in game.
        if (intent.getBooleanExtra(EXTRA_START_PAUSED, false)) { paused = true; armed = true }
        running = true
        worker = Thread(::loop, "fisch-macro").apply { start() }
        instance = this
        status(if (armed) "Ready" else "Running")
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        instance = null
        TapService.instance?.onMacroStopped()
        // The worker reads pixels straight from the capture buffer: let it leave its frame before
        // the reader is closed (reading a closed Image buffer can crash the whole app process).
        worker?.let { w -> if (w !== Thread.currentThread()) { w.interrupt(); runCatching { w.join(Config.WORKER_STOP_MS) } } }
        display?.release()
        reader?.close()
        projection?.stop()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ setup

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("macro", "Lunar Macro", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, MacroService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val notif = Notification.Builder(this, "macro")
            .setContentTitle("Lunar Macro running")
            .setContentText("Tap Stop to end")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notif)
        }
    }

    private fun startCapture(code: Int, data: Intent) {
        val (sw, sh) = Screen.landscapeSize(this)
        val w = (sw * Config.CAPTURE_SCALE).toInt()
        val h = (sh * Config.CAPTURE_SCALE).toInt()

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val proj = mpm.getMediaProjection(code, data)
        // Required on Android 14+ before creating the virtual display
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, Handler(Looper.getMainLooper()))

        val rdr = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        display = proj.createVirtualDisplay(
            "fisch-macro", w, h, resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rdr.surface, null, null)
        projection = proj
        reader = rdr
    }

    // ------------------------------------------------------------------ screen reading

    /** A captured frame, read straight from the screen buffer (no copy). pixel(x, y) = 0xRRGGBB. */
    private class Frame(override val w: Int, override val h: Int, buf: java.nio.ByteBuffer, stride: Int) : Pixels {
        // RGBA bytes read as big-endian ints = 0xRRGGBBAA: one read per pixel.
        private val px = buf.order(java.nio.ByteOrder.BIG_ENDIAN).asIntBuffer()
        private val rowInts = stride / 4
        override fun pixel(x: Int, y: Int): Int = px.get(y * rowInts + x) ushr 8
    }

    /** Waits for the next screen frame and runs [block] on it. Returns null if stopped. */
    private fun <T> withFrame(block: (Frame) -> T): Result<T>? {
        while (running) {
            val img = reader?.acquireLatestImage()
            if (img == null) { Thread.sleep(2); continue }
            img.use {
                val plane = it.planes[0]
                return Result.success(block(Frame(it.width, it.height, plane.buffer, plane.rowStride)))
            }
        }
        return null
    }

    private val shakeDetector = ShakeDetector()

    /** Settings and our overlay areas for the SHAKE ring test, in frame pixels. */
    private fun shakeParams(f: Frame): ShakeDetector.Params {
        val r = (Config.SHAKE_RADIUS * f.h).toInt()
        val sx = f.w.toFloat() / Screen.landscapeSize(this).first
        // Only the floating bar (its ⚙ is ring-like) needs a wide margin; the status strip is a flat
        // pill, and a margin around it used to hide SHAKE buttons near the top centre.
        val own = listOfNotNull(
            TapService.instance?.overlayBounds?.let { b -> ShakeDetector.Box(((b.left - r * 2) * sx).toInt(), ((b.top - r * 2) * sx).toInt(),
                ((b.right + r * 2) * sx).toInt(), ((b.bottom + r * 2) * sx).toInt()) },
            TapService.instance?.stripBounds?.let { b -> ShakeDetector.Box((b.left * sx).toInt(), (b.top * sx).toInt(),
                (b.right * sx).toInt(), (b.bottom * sx).toInt()) })
        return ShakeDetector.Params(Settings.shakeRingBrightness, Settings.shakeInsideMax, Settings.shakeRingHits,
            Settings.castX, Settings.castY, own)
    }

    private fun findShake(f: Frame, skip: Pair<Float, Float>? = null) = shakeDetector.find(f, skip, shakeParams(f))

    private fun findShakeHidden(f: Frame, skip: Pair<Float, Float>?): Pair<Float, Float>? {
        val hit = shakeDetector.findShakeHidden(f, skip)
        if (hit != null) LogBook.d(TAG, shakeDetector.lastHidden ?: "hidden SHAKE")
        return hit
    }

    /**
     * (x, y) fractions of the lowest falling note - the next one to land - or null. Scans upwards from just
     * above the bar; skips the strip right above the fish line, where the fish's own icon sits.
     */
    private fun findNote(f: Frame, fishX: Float, colors: List<Pair<Int, Int>>): Pair<Float, Float>? {
        val x0 = (Settings.reelXStart * f.w).toInt()
        val x1 = (Settings.reelXEnd * f.w).toInt().coerceAtMost(f.w - 1)
        val fx = (fishX * f.w).toInt()
        val excl = (Config.NOTE_FISH_EXCLUDE * f.w).toInt()
        val yTop = (Settings.noteTop * f.h).toInt().coerceIn(0, f.h - 1)
        var y = (Settings.noteBottom * f.h).toInt().coerceIn(0, f.h - 1)
        while (y > yTop) {
            var sum = 0L; var n = 0
            var x = x0
            while (x < x1) {
                if (abs(x - fx) > excl) {
                    val c = f.pixel(x, y)
                    if (colors.any { (col, tol) -> matches(c, col, tol) }) { sum += x; n++ }
                }
                x += 3
            }
            if (n >= 2) return (sum.toFloat() / n / f.w) to (y.toFloat() / f.h)
            y -= 3
        }
        return null
    }

    // ------------------------------------------------------------------ macro loop

    private fun loop() {
        try {
            Settings.load(this)
            SessionStats.reset()
            Thread.sleep(Settings.startDelayMs)
            while (running) {
                if (paused) { pauseCapture(); continue }
                Settings.load(this)
                if (Appraise.load(this).on) { appraise(); continue }
                val roundStart = System.currentTimeMillis()
                // Reading the rod name (OCR) every round is slow: do it every few rounds, or when no
                // hotbar slot is selected (rod not in hand).
                // Also re-read it straight away when a different hotbar slot is selected.
                val sig = withFrame { slotSignature(it) }?.getOrNull()
                val rodInHand = sig != null
                val switched = sig != null && lastSlotSig != null && sig.differsFrom(lastSlotSig!!)
                if (!rodInHand || switched || roundsSinceRodCheck >= Config.ROD_CHECK_EVERY) {
                    if (switched) LogBook.d(TAG, "hotbar slot changed: re-reading the rod")
                    if (!autoPickConfig()) ensureRodEquipped()
                    roundsSinceRodCheck = 0
                    lastSlotSig = withFrame { slotSignature(it) }?.getOrNull()
                }
                roundsSinceRodCheck++
                status("Casting")
                cast()
                val game = shakeUntilReel()
                val gameStart = System.currentTimeMillis()
                when (game) {
                    Game.REEL -> reel()
                    Game.RHYTHM -> rhythm()
                    Game.CLOCK -> clock()
                    Game.DUAL -> dual()
                    Game.ZODIAC -> if (zodiac() && running && !paused) reel()
                    Game.NONE -> {
                        // The expected minigame never came: maybe the rod was swapped in the same slot
                        // and this is the wrong config. Read the rod name again next round.
                        roundsSinceRodCheck = Config.ROD_CHECK_EVERY
                        if (running && !paused && !shakeSeenThisRound && !ensureTouchWorks("nothing happened all round")) break
                    }
                }
                // Cast check self-off: no Power bar seen, yet a real bite came (a minigame of 1.5 s+, not a ghost
                // reel; or a SHAKE), or no bar two rounds in a row: it can't see the bar here.
                val roundEnd = System.currentTimeMillis()
                val gameEnd = if (gameEndedAt in gameStart..roundEnd) gameEndedAt else roundEnd
                SessionStats.round(Settings.activeProfile(this) ?: Settings.DEFAULT_CONFIG, roundEnd - roundStart,
                    if (game != Game.NONE) gameEnd - gameStart else null)
                if (game != Game.NONE) { LogBook.d(TAG, "stats: " + SessionStats.line()); TapService.instance?.refreshOverlay() }
                val bit = shakeSeenThisRound || (game != Game.NONE && System.currentTimeMillis() - gameStart >= Config.REAL_GAME_MS)
                if (castSeen) unseenRounds = 0 else unseenRounds++
                if (!castSeen && castCheckOn && (bit || unseenRounds >= 2)) {
                    castCheckOn = false
                    LogBook.d(TAG, "cast check off: no Power bar seen but a fish bit anyway (or twice in a row)")
                }
            }
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            Log.e(TAG, "macro crashed", e)
            runCatching { TapService.instance?.setHolding(false, Settings.holdX, Settings.holdY) }
            stopSelf()
        }
    }

    /**
     * Paused: save battery. Either detach the screen copy (instant resume) or, if the user chose
     * "Stop recording", end the whole session (Android needs fresh permission to record again).
     */
    private fun pauseCapture() {
        if (Settings.stopOnPause && !pausedForSettings && !armed) {
            LogBook.d(TAG, "paused -> stopping screen recording")
            status("Stopped")
            stopSelf()
            running = false
            return
        }
        status(when { armed -> "Ready - tap ▶"; pausedForSettings -> "Paused (settings)"; else -> "Paused" })
        LogBook.d(TAG, "paused -> screen capture off")
        display?.surface = null            // no more frames copied while paused
        while (running && paused) Thread.sleep(150)
        armed = false
        display?.surface = reader?.surface // resume capturing
        reader?.acquireLatestImage()?.close() // drop any stale frame from before the pause
        LogBook.d(TAG, "resumed -> screen capture on")
    }

    /** A SHAKE was found in the current round (else, if no minigame came either, check touch works). */
    @Volatile private var shakeSeenThisRound = false

    /** Rounds since the rod name was last read; starts high so the first round checks. */
    private var roundsSinceRodCheck = Int.MAX_VALUE / 2
    /** The selected hotbar slot when the rod name was last read. */
    private var lastSlotSig: SlotSig? = null

    /** Which hotbar slot is selected (the slots are see-through, so their pixels can't tell rods apart). */
    private class SlotSig(val slot: Int) { fun differsFrom(o: SlotSig) = slot != o.slot }

    private fun slotSignature(f: Frame): SlotSig? =
        (1..9).firstOrNull { slotState(f, it) == Slot.SELECTED }?.let { SlotSig(it) }

    /** The pause after a catch, before the next cast. */
    /**
     * After a catch: cast again as soon as the game is idle. The hotbar is hidden during a minigame and
     * comes back the moment it ends (video 2026-12-04: back at the reel's close, while the old fixed wait
     * cast ~4 s later). Wait for it (2 frames), then a short settle; "Wait after catch" is only the cap.
     */
    /** When the last minigame ended (afterCatch's start), for the reel time in [SessionStats]. */
    private var gameEndedAt = 0L

    private fun afterCatch() {
        gameEndedAt = System.currentTimeMillis()
        val end = System.currentTimeMillis() + Settings.afterCatchMs
        var seen = 0
        while (running && System.currentTimeMillis() < end) {
            if (withFrame { hotbarBack(it) }?.getOrNull() == true) { if (++seen >= 2) break } else seen = 0
            Thread.sleep(30)
        }
        if (seen >= 2) Thread.sleep(minOf(Config.CAST_SETTLE_MS, maxOf(0L, end - System.currentTimeMillis())))
    }

    /** The hotbar is back = the minigame is over. Idle screens: 8-9 of 9 slot borders look like borders;
     *  minigames 0-7 (Bellona's Waraxe's white bars give 7), so this needs 8 (screenshots 2026-12-04). */
    private fun hotbarBack(f: Frame) = borderCount(f) >= Config.HOTBAR_BACK

    private fun borderCount(f: Frame): Int {
        fun border(i: Int): Int {
            val x = ((Config.HOTBAR_X0 + (i - 1) * Config.HOTBAR_PITCH + Config.HOTBAR_BORDER_INSET) * f.w).toInt()
            return f.pixel(x.coerceIn(0, f.w - 1), (Config.HOTBAR_BORDER_Y * f.h).toInt().coerceIn(0, f.h - 1))
        }
        fun unselected(c: Int) = matches(c, 0x1E1E1E, 4) || matches(c, 0xB5B671, 6)
        fun brightBorder(c: Int) = maxOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF) >= 200 &&
            (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF) >= 450
        return (1..9).count { unselected(border(it)) || brightBorder(border(it)) }
    }

    private fun tapper(): TapService =
        TapService.instance ?: throw IllegalStateException("Accessibility service is off")

    private enum class Slot { SELECTED, NOT_SELECTED, HOTBAR_HIDDEN }

    /**
     * Is hotbar slot [n] selected? The selected slot's top border is a see-through white (every channel
     * 180+ over any background); others are exactly (30,30,30), or (181,182,113) for favourites.
     */
    private fun slotState(f: Frame, n: Int): Slot {
        fun border(i: Int): Int {
            val x = ((Config.HOTBAR_X0 + (i - 1) * Config.HOTBAR_PITCH + Config.HOTBAR_BORDER_INSET) * f.w).toInt()
            return f.pixel(x.coerceIn(0, f.w - 1), (Config.HOTBAR_BORDER_Y * f.h).toInt().coerceIn(0, f.h - 1))
        }
        // Unselected slots usually have a (30,30,30) border, favourites (181,182,113). The SELECTED slot's
        // border is bright: white for most rods, coloured for some (Castbound: pink 255,147,177).
        fun unselected(c: Int) = matches(c, 0x1E1E1E, 4) || matches(c, 0xB5B671, 6)
        fun brightBorder(c: Int) = maxOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF) >= 200 &&
            (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF) >= 450
        // Hotbar showing = nearly all slot borders look like slot borders.
        if ((1..9).count { unselected(border(it)) || brightBorder(border(it)) } < 7) return Slot.HOTBAR_HIDDEN
        // Selected = a bright border that isn't the favourite colour. (Not "anything but grey": some
        // rods' slots have coloured borders while unselected, e.g. dark teal.)
        val b = border(n)
        return if (brightBorder(b) && !matches(b, 0xB5B671, 6)) Slot.SELECTED else Slot.NOT_SELECTED
    }

    /** Selects the rod's hotbar slot if the rod isn't already in hand (tapping a selected slot would unequip it). */
    private fun ensureRodEquipped() {
        val slot = Settings.rodSlot
        if (slot !in 1..9) return
        repeat(3) {
            val state = withFrame { slotState(it, slot) }?.getOrNull() ?: return
            if (state != Slot.NOT_SELECTED) return  // already in hand, or hotbar not showing
            LogBook.d(TAG, "equipping rod from slot $slot")
            status("Equipping")
            val x = Config.HOTBAR_X0 + (slot - 1) * Config.HOTBAR_PITCH + Config.HOTBAR_SLOT_W / 2
            tapper().tap(x, Config.HOTBAR_TAP_Y)
            Thread.sleep(Config.EQUIP_WAIT_MS)
        }
    }

    private val textReader by lazy {
        com.google.mlkit.vision.text.TextRecognition.getClient(
            com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private var lastRodText = ""

    /** OCR lines (text + centre, screen fractions) in a box of the current frame; empty if none / unreadable. */
    private fun readLines(x0f: Float, y0f: Float, x1f: Float, y1f: Float, scale: Int = 1): List<Triple<String, Float, Float>> {
        val shot = withFrame { f ->
            val x0 = (x0f * f.w).toInt(); val y0 = (y0f * f.h).toInt()
            val w = ((x1f - x0f) * f.w).toInt().coerceAtMost(f.w - x0); val h = ((y1f - y0f) * f.h).toInt().coerceAtMost(f.h - y0)
            val px = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) px[y * w + x] = f.pixel(x0 + x, y0 + y) or (0xFF shl 24)
            val b = android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888)
            // bigger text reads better (the italic result message garbles at its real size)
            Triple(if (scale > 1) android.graphics.Bitmap.createScaledBitmap(b, w * scale, h * scale, true) else b, f.w * scale, f.h * scale)
        }?.getOrNull() ?: return emptyList()
        val (bmp, fw, fh) = shot
        val text = runCatching {
            com.google.android.gms.tasks.Tasks.await(textReader.process(com.google.mlkit.vision.common.InputImage.fromBitmap(bmp, 0)),
                2, java.util.concurrent.TimeUnit.SECONDS)
        }.getOrNull() ?: return emptyList()
        return text.textBlocks.flatMap { it.lines }.mapNotNull { l ->
            val b = l.boundingBox ?: return@mapNotNull null
            Triple(l.text, x0f + b.exactCenterX() / fw, y0f + b.exactCenterY() / fh)
        }
    }

    /**
     * Auto appraise (Appraise.kt): tap "Can you appraise it again? [price]" (or the first "Can you appraise this
     * fish?" / "Yes!"), read the "Appraised …" message, stop on a wanted mutation / Shiny / Sparkling or a limit.
     * Stopping pauses the macro, so ▶ goes on with the next fish.
     */
    private fun appraise() {
        val p = Appraise.load(this)
        val t = tapper()
        var tries = 0; var spent = 0L
        fun toastLine() = Appraise.appraisedLine(
            readLines(Appraise.TOAST_X0, Appraise.TOAST_Y0, Appraise.TOAST_X1, Appraise.TOAST_Y1, scale = 2).map { it.first })
        var lastToast = toastLine() ?: ""
        LogBook.d(TAG, "appraise: start (want ${p.wanted}, max ${if (p.maxTries > 0) p.maxTries else "∞"} tries / ${if (p.maxSpend > 0) p.maxSpend else "∞"} C$)")
        Appraise.runStarted(this)
        fun stop(why: String) {
            val sum = "$tries tries · ${Appraise.money(spent)}"
            LogBook.d(TAG, "appraise: $why ($sum)"); Appraise.runEnded(this, why)
            status("Appraise: $why"); TapService.instance?.toast("Appraise: $why\n$sum spent"); paused = true
        }
        var lastDialog = System.currentTimeMillis()
        while (running && !paused && Appraise.load(this).on) {
            if (p.maxTries > 0 && tries >= p.maxTries) return stop("max tries reached")
            status("Appraising · $tries tries · ${Appraise.money(spent)}")
            val lines = readLines(Appraise.CHOICE_X0, Appraise.CHOICE_Y0, Appraise.CHOICE_X1, Appraise.CHOICE_Y1, scale = 2)
            val ask = lines.firstOrNull { it.first.contains("apprais", true) && !it.first.contains("how", true) && it.first.contains("can you", true) }
            // "Can you appraise this fish?" (first time) only opens her price question: no appraisal, no cost yet
            if (ask != null && Appraise.price(ask.first) == null && ask.first.contains("this", true)) {
                t.tap(ask.second, ask.third)
                LogBook.d(TAG, "appraise: tap '${ask.first}' (opens the price question)")
                lastDialog = System.currentTimeMillis(); Thread.sleep(1500); continue
            }
            var pick = ask; var costText = ask?.first ?: ""
            if (pick == null) {
                // Her "Sure! That'll cost 180 C$. Ready?" with 1. Yes! / 2. No under it. The choices are small white
                // text on the player's white bubble and OCR often misses "Yes" (live run 2026-12-12), so: the line
                // under "Ready?", or the spot where Yes sits.
                val ready = readLines(Appraise.CHOICE_X0, Appraise.READY_Y0, Appraise.CHOICE_X1, Appraise.READY_Y1, scale = 2)
                    .firstOrNull { it.first.contains("ready", true) }
                val yes = lines.firstOrNull { Appraise.isYes(it.first) }
                if (ready != null) {
                    pick = yes ?: lines.filter { it.third > ready.third + 0.01f }.minByOrNull { it.third }
                        ?: Triple("Yes (under 'Ready?')", ready.second, ready.third + Appraise.YES_BELOW)
                    costText = ready.first
                } else pick = yes
            }
            if (pick == null) {
                if (System.currentTimeMillis() - lastDialog > Appraise.DIALOG_WAIT_MS) return stop("no Appraiser dialog - talk to her, then press ▶")
                Thread.sleep(300); continue
            }
            val cost = Appraise.price(costText) ?: Appraise.price(pick.first) ?: 0L
            if (p.maxSpend > 0 && spent + cost > p.maxSpend) return stop("C$ limit reached")
            t.tap(pick.second, pick.third)
            tries++; spent += cost
            Appraise.tried(this, cost)
            LogBook.d(TAG, "appraise: tap '${pick.first}' (#$tries, $cost C$)")
            // the result message: wait for a new "Appraised ..." line
            val until = System.currentTimeMillis() + Appraise.RESULT_WAIT_MS
            var toast: String? = null
            while (running && System.currentTimeMillis() < until) {
                Thread.sleep(250)
                val tl = toastLine()
                if (tl != null && tl != lastToast) { toast = tl; break }
            }
            if (toast != null) {
                lastToast = toast
                LogBook.d(TAG, "appraise: '$toast'")
                Appraise.hit(toast, p.wanted, p.shiny)?.let { return stop("got $it!") }
            }
            lastDialog = System.currentTimeMillis()
            Thread.sleep(400)
        }
    }

    /**
     * Auto-pick: reads the name on the selected hotbar slot and switches to the config with that rod
     * name (Default if none matches). Returns true if a rod is in hand (so don't re-equip from the
     * config's slot - you chose this rod).
     */
    private var matchedSlot = -1   // hotbar slot whose rod name last matched a config
    private var missReads = 0      // unreadable names in a row in that slot

    private fun autoPickConfig(): Boolean {
        if (!Settings.autoConfig(this)) return false
        val shot = withFrame { f ->
            val sel = (1..9).firstOrNull { slotState(f, it) == Slot.SELECTED } ?: return@withFrame null
            val x0 = ((Config.HOTBAR_X0 + (sel - 1) * Config.HOTBAR_PITCH) * f.w).toInt().coerceIn(0, f.w - 1)
            val w = (Config.HOTBAR_SLOT_W * f.w).toInt().coerceAtMost(f.w - x0)
            val y0 = (Config.HOTBAR_BORDER_Y * f.h).toInt().coerceIn(0, f.h - 1)
            val h = (0.135f * f.h).toInt().coerceAtMost(f.h - y0)
            val px = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) px[y * w + x] = f.pixel(x0 + x, y0 + y) or (0xFF shl 24)
            sel to android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888)
        }?.getOrNull() ?: return false
        val (slot, bmp) = shot
        val text = runCatching {
            com.google.android.gms.tasks.Tasks.await(
                textReader.process(com.google.mlkit.vision.common.InputImage.fromBitmap(bmp, 0)),
                2, java.util.concurrent.TimeUnit.SECONDS).text
        }.getOrElse { LogBook.d(TAG, "rod name: couldn't read ($it)"); return true }.replace('\n', ' ').trim()
        if (text.isEmpty()) return true
        val match = Settings.configForRod(this, text)
        // OCR sometimes garbles a name ("Blade Of ao Slorp", 2026-12-04) and that used to drop straight to
        // Default, whose colours can't see the rod's minigame: a wasted round. Same slot as the last match =
        // the same rod, so keep its config until AUTOPICK_MISSES reads in a row fail.
        if (match == null && slot == matchedSlot && ++missReads < Config.AUTOPICK_MISSES) {
            if (text != lastRodText) { LogBook.d(TAG, "rod in slot $slot: \"$text\" -> no match, keeping ${Settings.activeProfile(this)} ($missReads)"); lastRodText = text }
            return true
        }
        if (match != null) { matchedSlot = slot; missReads = 0 } else matchedSlot = -1
        val want = match ?: Settings.DEFAULT_CONFIG
        if (text != lastRodText) { LogBook.d(TAG, "rod in slot $slot: \"$text\" -> config $want"); lastRodText = text }
        if (want != Settings.activeProfile(this) && Settings.loadProfile(this, want) == null) {
            Settings.load(this)
            status("Config: $want")
            TapService.instance?.refreshOverlay()
        }
        return true
    }

    private fun cast() {
        // Quick cast (app switch): a short hold instead of holding for a Perfect cast. A plain tap didn't
        // cast at all (live 2026-12-04: 3 taps, no bite), so it's a QUICK_CAST_HOLD_MS hold.
        val quick = Settings.quickCast(this)
        val holdMs = if (quick) Config.QUICK_CAST_HOLD_MS else Settings.castHoldMs
        LogBook.d(TAG, if (quick) "cast (quick ${holdMs}ms)" else "cast")
        var landed = holdAndWatchCast(holdMs, quick)
        // A cast sent during a catch animation is swallowed: no Power bar, no bite, and the macro used to stand
        // still until "Recast after" (31 s, Masterline video 2026-12-07; 2 of 12 casts). The red Power bar
        // shows in every cast that lands, so no bar = cast once more.
        castRetried = false
        if (!landed && castCheckOn) {
            LogBook.d(TAG, "cast didn't land (no Power bar), casting again")
            Thread.sleep(Config.CAST_RETRY_WAIT_MS)
            landed = holdAndWatchCast(holdMs, quick)
            castRetried = true
            if (!landed) LogBook.d(TAG, "cast: still no Power bar")
        }
        castSeen = landed
        // The cast's Power bar must be gone now. If it's still up, the game never got the finger lift:
        // Android's touch state is stuck. Try one quick tap to release it; if that fails, stop and say so.
        if (withFrame { powerBarShowing(it) }?.getOrNull() == true) {
            LogBook.d(TAG, "cast: Power bar still showing - touch looks stuck")
            if (!ensureTouchWorks("cast never released")) return
            tapper().tap(Settings.castX, Settings.castY)
            Thread.sleep(800)
            if (withFrame { powerBarShowing(it) }?.getOrNull() == true) touchStuckStop("cast never released")
        }
    }

    /** Whether the last cast showed its Power bar, and whether it was retried (see [castCheckOn]). */
    private var castSeen = true
    private var castRetried = false
    /** Off for the rest of the session once a round with "no Power bar" on both tries still got a bite:
     *  the check can't see the bar here, and retrying would only cancel good casts. */
    private var castCheckOn = true
    private var unseenRounds = 0

    /** Holds the cast and waits as before, watching the frames for the cast's red Power bar. */
    private fun holdAndWatchCast(holdMs: Long, quick: Boolean): Boolean {
        tapper().hold(Settings.castX, Settings.castY, holdMs)
        val end = System.currentTimeMillis() + holdMs + if (quick) Config.QUICK_CAST_WAIT_MS else 500
        var seen = false
        while (System.currentTimeMillis() < end) {
            if (!seen && withFrame { castBarShowing(it) }?.getOrNull() == true) seen = true
            Thread.sleep(if (seen) 20 else 15)
        }
        return seen
    }

    /** The cast Power bar: a thin vertical red fill (~6 px wide, 0.09-0.19 of the height) next to the player.
     *  Looks for a red column run >= [Config.CAST_BAR_MIN_H] of the height in the middle of the screen (the
     *  overlay's red button is far left). Video ml1.mp4: 9/9 landed casts seen, the 2 swallowed ones and
     *  300 idle frames not; 68 calib screenshots peak at 0.061. */
    private fun castBarShowing(f: Frame): Boolean {
        val x0 = (0.30f * f.w).toInt(); val x1 = (0.80f * f.w).toInt()
        val y0 = (0.15f * f.h).toInt(); val y1 = (0.80f * f.h).toInt()
        val need = (Config.CAST_BAR_MIN_H * f.h).toInt()
        var x = x0
        while (x < x1) {
            var run = 0
            for (y in y0 until y1) {
                val c = f.pixel(x, y)
                val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
                if (r >= 150 && g <= 100 && b <= 100 && r - g >= 70) { if (++run >= need) return true } else run = 0
            }
            x += 2
        }
        return false
    }

    /**
     * Checks that injected touches still arrive; if not, repairs stuck fingers (no phone restart
     * needed) and checks again. Returns false (and stops the macro) if it can't be repaired.
     */
    private fun ensureTouchWorks(why: String): Boolean {
        val t = TapService.instance ?: return true
        val ok = t.touchWorks() ?: return true          // overlay hidden: can't tell
        if (ok) return true
        LogBook.d(TAG, "touch check failed ($why): repairing stuck fingers")
        status("Fixing stuck touch")
        if (t.repairStuckTouches()) { LogBook.d(TAG, "stuck touch repaired"); return true }
        touchStuckStop(why)
        return false
    }

    private fun touchStuckStop(why: String) {
        LogBook.d(TAG, "touch is stuck ($why) - stopping")
        status("Touch stuck - restart phone")
        TapService.instance?.toast("Lunar Macro: phone touch is stuck ($why) and couldn't be repaired. Restart the phone, then start again.")
        running = false
        stopSelf()
    }

    /** The cast "Power" bar (bright blue-violet fill across the screen centre) is on screen. */
    private fun powerBarShowing(f: Frame): Boolean {
        val y = (Config.POWER_BAR_Y * f.h).toInt()
        var n = 0; var total = 0
        var x = (0.40f * f.w).toInt()
        while (x < (0.60f * f.w).toInt()) {
            val c = f.pixel(x, y)
            val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
            if (b >= 240 && r in 100..215 && g in 90..135) n++
            total++; x += 8
        }
        return n * 100 >= total * 40
    }

    private enum class Game { NONE, REEL, RHYTHM, ZODIAC, CLOCK, DUAL }

    /** Waits/shakes until a minigame appears. Returns which one (NONE = gave up). */
    private fun shakeUntilReel(): Game {
        val mode = Settings.minigame
        var deadline = System.currentTimeMillis() + Settings.biteTimeoutMs
        var lastShake: Pair<Float, Float>? = null; var lastShakeAt = 0L
        val shakeStart = System.currentTimeMillis()
        shakeSeenThisRound = false
        status("Waiting")
        // Each SHAKE tap extends [deadline]; this cap never moves, so a SHAKE look-alike that keeps
        // getting tapped can't hold the macro here forever (it recasts instead).
        val hardEnd = shakeStart + Settings.biteTimeoutMs * Config.SHAKE_PHASE_MAX_FACTOR
        while (running && !paused && System.currentTimeMillis() < minOf(deadline, hardEnd)) {
            val t0 = System.nanoTime()
            // Only look for the minigame the active profile says this rod uses.
            val wanted = when (mode) { "rhythm" -> Game.RHYTHM; "zodiac" -> Game.ZODIAC; "clock" -> Game.CLOCK; "dual" -> Game.DUAL; else -> Game.REEL }
            val (game, shake) = withFrame { f ->
                val up = when (wanted) {
                    Game.RHYTHM -> rhythmShowing(f)
                    Game.CLOCK -> clockRead(f) != null
                    Game.DUAL -> Settings.dualTracks.let { t -> t.size == 4 && ReelReader.read(f, t[0], t[1]) != null && ReelReader.read(f, t[2], t[3]) != null }
                    Game.ZODIAC -> zodiacStars(f) >= 0
                    // The hotbar is hidden during every real reel. A "reel" with the hotbar up is the last bar
                    // still fading after a catch (2026-12-07: ghost reels of 17-130 ms right after a catch).
                    else -> ReelReader.read(f) != null && !hotbarBack(f)
                }
                // The button we just tapped fades out for a moment: don't tap it again.
                val skip = lastShake.takeIf { System.currentTimeMillis() - lastShakeAt < Config.SHAKE_SAME_SPOT_MS }
                if (up) wanted to null else Game.NONE to (findShake(f, skip) ?: run {
                    // Nothing found for a while: maybe the button is hidden under the bait text.
                    val idle = System.currentTimeMillis() - maxOf(lastShakeAt, shakeStart)
                    if (idle > Config.SHAKE_HIDDEN_AFTER_MS) findShakeHidden(f, skip) else null
                })
            }?.getOrNull() ?: return Game.NONE
            val ms = (System.nanoTime() - t0) / 1_000_000
            if (game != Game.NONE) return game
            shake?.let { (x, y) ->
                LogBook.d(TAG, "shake at $x,$y (found in ${ms}ms)")
                status("Shaking")
                tapper().tap(x, y)
                lastShake = x to y; lastShakeAt = System.currentTimeMillis(); shakeSeenThisRound = true
                deadline = System.currentTimeMillis() + Settings.biteTimeoutMs  // still shaking, keep going
                Thread.sleep(Settings.shakeTapPauseMs)
            }
        }
        LogBook.d(TAG, when {
            paused -> "paused"
            System.currentTimeMillis() >= hardEnd -> "shake phase too long (SHAKE look-alike?), recasting"
            else -> "shake timed out, recasting"
        })
        return Game.NONE
    }

    // ------------------------------------------------------------------ zodiac minigame

    /** Lit stars (signs done), or -1 if the zodiac star row isn't on screen. */
    private fun zodiacStars(f: Frame): Int {
        val y = (Config.ZODIAC_STAR_Y * f.h).toInt().coerceIn(0, f.h - 1)
        var lit = 0; var unlit = 0
        for (i in 0 until 12) {
            val x = ((Config.ZODIAC_STAR_X0 + i * Config.ZODIAC_STAR_PITCH) * f.w).toInt().coerceIn(0, f.w - 1)
            val c = f.pixel(x, y)
            if (matches(c, 0xFFFFFF, 20)) lit++ else if (matches(c, Config.ZODIAC_STAR_UNLIT, 15)) unlit++
        }
        return if (lit + unlit >= 8) lit else -1  // the moving ♪ "fish" can cover a few stars
    }

    /** Edge energy (outline detail) in each sign slot; the moving white fish line is left out. */
    private fun zodiacSlotEnergy(f: Frame, slots: List<Float>): IntArray {
        val y0 = (Config.ZODIAC_BAND_TOP * f.h).toInt(); val y1 = (Config.ZODIAC_BAND_BOTTOM * f.h).toInt()
        val half = (Config.ZODIAC_SLOT_HALF_W * f.w).toInt()
        fun lum(x: Int, y: Int): Int { val c = f.pixel(x, y); return ((c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)) / 3 }
        fun white(x: Int, y: Int): Boolean { val c = f.pixel(x, y); return minOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF) >= 200 }
        val out = IntArray(slots.size)
        for (i in slots.indices) {
            val cx = (slots[i] * f.w).toInt()
            val x0 = (cx - half).coerceAtLeast(0); val x1 = (cx + half).coerceAtMost(f.w - 3)
            // Columns that are mostly white = the fish line: skip them and 24px around.
            val skip = BooleanArray(x1 - x0 + 1)
            var x = x0
            while (x <= x1) {
                var w = 0; var n = 0; var y = y0
                while (y < y1) { if (white(x, y)) w++; n++; y += 2 }
                if (w * 10 > n * 6) for (k in (x - 24 - x0).coerceAtLeast(0)..(x + 24 - x0).coerceAtMost(x1 - x0)) skip[k] = true
                x += 2
            }
            var e = 0; var y = y0
            while (y < y1 - 2) {
                x = x0
                while (x < x1) {
                    if (!skip[x - x0]) { val l = lum(x, y); e += abs(lum(x + 2, y) - l) + abs(lum(x, y + 2) - l) }
                    x += 2
                }
                y += 2
            }
            out[i] = e
        }
        return out
    }

    /**
     * Stellarwave Melody (zodiac). The remaining signs pop into their slots one at a time, IN ZODIAC
     * ORDER (seen on a recording). So: watch which slot fills 1st, 2nd, 3rd... and tap them in that
     * order, once each, waiting for each star. No sign recognition, no repeated tapping.
     * The puzzle can vanish and come back (it starts a new round with the remaining signs).
     */
    /**
     * Per-slot edge energy of an EMPTY slot, taken from the start of a round in which a sign later
     * appeared in that slot (so it was definitely empty then). The game often shows the next sign
     * before the macro notices the puzzle; comparing the round's first frame against these catches it.
     */
    private val zodiacEmptyRef: HashMap<Int, Int> by lazy { loadZodiacEmpty() }

    /** Saved per capture size, so a different screen/resolution never reuses wrong values. */
    private fun zodiacEmptyFile() = java.io.File(getExternalFilesDir(null), "zodiac_empty.properties")
    private var zodiacFrameKey = ""

    private fun loadZodiacEmpty(): HashMap<Int, Int> {
        val out = HashMap<Int, Int>()
        runCatching {
            val p = java.util.Properties().apply { zodiacEmptyFile().inputStream().use { load(it) } }
            val (w, h) = Screen.landscapeSize(this)
            // Energies were measured at specific slot x positions: recalibrating them invalidates the data.
            if (p.getProperty("size") == "${w}x$h" && p.getProperty("slots") == zodiacSlotsKey())
                p.stringPropertyNames().filter { it.startsWith("slot") }
                    .forEach { k -> p.getProperty(k).toIntOrNull()?.let { out[k.removePrefix("slot").toInt()] = it } }
        }
        LogBook.d(REEL_TAG, "zodiac: ${out.size} empty slots remembered")
        return out
    }

    private fun zodiacSlotsKey() = Settings.zodiacSlotsX.joinToString(",") { "%.4f".format(java.util.Locale.ROOT, it) }

    private fun saveZodiacEmpty() = runCatching {
        val (w, h) = Screen.landscapeSize(this)
        val p = java.util.Properties()
        p.setProperty("size", "${w}x$h")
        p.setProperty("slots", zodiacSlotsKey())
        zodiacEmptyRef.forEach { (i, v) -> p.setProperty("slot$i", v.toString()) }
        zodiacEmptyFile().outputStream().use { p.store(it, "Stellarwave: edge energy of each empty sign slot") }
    }

    /** Plays the puzzle. Returns true if it timed out into the reel bar (then play that). */
    private fun zodiac(): Boolean {
        Settings.load(this)
        LogBook.d(TAG, "zodiac (profile: ${Settings.activeProfile(this) ?: "none"})")
        val t = tapper()
        val slots = Settings.zodiacSlotsX
        val y = Settings.zodiacY
        val threshold = Settings.zodiacAppear

        if (Settings.zodiacManual) {
            status("Your turn")
            var seen = System.currentTimeMillis()
            while (running && !paused) {
                val up = withFrame { zodiacStars(it) >= 0 }?.getOrNull() ?: break
                if (up) seen = System.currentTimeMillis()
                else if (System.currentTimeMillis() - seen > Config.ZODIAC_LOST_MS) break
                Thread.sleep(100)
            }
            LogBook.d(TAG, "zodiac: player finished")
            afterCatch()
            return false
        }

        status("Zodiac")
        var lastSeen = System.currentTimeMillis()
        var reelSince = 0L
        // ---- per round state
        var roundStart = 0L; var litAtStart = 0
        var base: IntArray? = null; var startBase: IntArray? = null
        val order = ArrayList<Int>()
        val aboveSince = LongArray(slots.size)
        var tries = 0; var lastTapAt = 0L; var lastLit = -1
        var handedOver = false
        val used = HashSet<Int>()            // slots whose tap lit a star
        val triedThisSign = HashSet<Int>()   // slots tapped for the current sign
        var lastTapSlot = -1
        var secondPass = false; var passPauseUntil = 0L

        fun newRound(lit: Int, now: Long) {
            roundStart = now; litAtStart = lit; base = null; startBase = null; order.clear()
            aboveSince.fill(0L); tries = 0; lastTapAt = 0L; lastLit = lit; handedOver = false
            used.clear(); triedThisSign.clear(); lastTapSlot = -1; secondPass = false; passPauseUntil = 0L
            LogBook.d(REEL_TAG, "zodiac round: stars=$lit")
        }

        while (running && !paused) {
            val r = withFrame { f ->
                val lit = zodiacStars(f)
                if (lit < 0) null else lit to zodiacSlotEnergy(f, slots)
            }?.getOrNull()
            val now = System.currentTimeMillis()
            if (r == null) {
                // Puzzle gone and Stellarwave's reel bar is up (it timed out): play the bar.
                // Held for 300ms: the ♪ crossing the star row can hide the puzzle for a moment.
                if (Settings.fishByContrast && withFrame { ReelReader.read(it) != null }?.getOrNull() == true) {
                    if (reelSince == 0L) reelSince = now
                    else if (now - reelSince >= 300) { LogBook.d(TAG, "zodiac -> reel bar"); saveZodiacEmpty(); return true }
                } else reelSince = 0L
                if (now - lastSeen > Config.ZODIAC_LOST_MS) break
                if (now - lastSeen > 300) roundStart = 0L   // puzzle went away: next sighting is a new round
                continue
            }
            if (roundStart == 0L) newRound(r.first, now)
            lastSeen = now
            val (lit, energy) = r
            if (lit >= 12) { Thread.sleep(50); continue }

            // 1) Learn the order the signs appear in (after the panel fade-in has settled).
            val needed = 12 - litAtStart
            if (now - roundStart >= Config.ZODIAC_SETTLE_MS && order.size < needed) {
                val b = base?.also { for (i in it.indices) it[i] = minOf(it[i], energy[i]) }
                    ?: energy.copyOf().also { first ->
                        base = first; startBase = first.copyOf()
                        // Signs already showing when the round started (vs. a known-empty slot).
                        for (i in slots.indices) {
                            val ref = zodiacEmptyRef[i] ?: continue
                            if (first[i] - ref > threshold && order.size < needed) {
                                order += i
                                LogBook.d(REEL_TAG, "zodiac sign #${litAtStart + order.size} already showing in slot $i")
                            }
                        }
                        // Slots not learned yet: compare with the typical (mostly empty) slot, and
                        // demand a bigger difference since this is a rougher guess. Tried after the above.
                        val typical = first.sorted()[first.size / 2]
                        for (i in slots.indices) {
                            if (i in zodiacEmptyRef || i in order) continue
                            if (first[i] - typical > threshold * 3 / 2 && order.size < needed) {
                                order += i
                                LogBook.d(REEL_TAG, "zodiac sign #${litAtStart + order.size} probably showing in slot $i (unlearned)")
                            }
                        }
                    }
                for (i in slots.indices) {
                    if (i in order) continue
                    // The reel bar's ends move over these slots: demand a stronger change there.
                    val need = if (slots[i] in 0.27f..0.31f || slots[i] in 0.69f..0.73f) threshold * 3 / 2 else threshold
                    if (energy[i] - b[i] > need) {
                        if (aboveSince[i] == 0L) aboveSince[i] = now
                        if (now - aboveSince[i] >= Config.ZODIAC_PERSIST_MS) {
                            order += i
                            startBase?.let { zodiacEmptyRef[i] = it[i] }   // it was empty at the start
                            LogBook.d(REEL_TAG, "zodiac sign #${litAtStart + order.size} appeared in slot $i")
                        }
                    } else aboveSince[i] = 0L
                }
            }

            // 2) Tap them in that order, one at a time. If a tap doesn't light a star, the next
            //    candidate is the next sign in the detected order (two signs appearing almost
            //    together can get swapped) - never the same slot twice for one sign.
            if (lit != lastLit) {
                if (lit > lastLit && lastTapSlot >= 0) used += lastTapSlot
                lastLit = lit; tries = 0; lastTapAt = 0L; triedThisSign.clear(); secondPass = false
            }
            if (handedOver) continue
            if (lastTapAt != 0L && now - lastTapAt < Config.ZODIAC_STAR_WAIT_MS) continue  // waiting for the star
            if (now < passPauseUntil) continue
            var candidate = order.firstOrNull { it !in used && it !in triedThisSign }
            val outOfTries = tries >= Config.ZODIAC_TRIES_PER_SIGN * (if (secondPass) 2 else 1)
            if ((candidate == null && triedThisSign.isNotEmpty() && order.size >= 12 - litAtStart) || outOfTries) {
                if (!secondPass) {
                    // One more pass over the same candidates after a short pause (max 2 taps per slot).
                    LogBook.d(TAG, "zodiac: sign #${lit + 1} didn't take, second pass")
                    secondPass = true; triedThisSign.clear(); passPauseUntil = now + Config.ZODIAC_RETRY_PAUSE_MS
                    continue
                }
                LogBook.d(TAG, "zodiac: sign #${lit + 1} didn't take, handing over")
                status("Zodiac: your turn"); handedOver = true; continue
            }
            if (candidate == null) continue   // next sign hasn't appeared yet
            t.tap(slots[candidate], y)
            tries++; lastTapAt = now; lastTapSlot = candidate; triedThisSign += candidate
            LogBook.d(REEL_TAG, "zodiac tap sign #${lit + 1} in slot $candidate (try $tries)")
        }
        LogBook.d(TAG, "zodiac done")
        saveZodiacEmpty()
        afterCatch()
        return false
    }

    // ------------------------------------------------------------------ moon clock minigame

    /**
     * One look at the Lullaby dial: for each 2-degree step of the half-ring (0 = right, 90 = top,
     * 180 = left), whether it's black right now and whether it's bright. Null if the ring isn't there.
     */
    private class ClockView(val black: BooleanArray, val bright: BooleanArray)

    private fun clockRead(f: Frame): ClockView? {
        val cx = Settings.clockX * f.w; val cy = Settings.clockY * f.h; val r0 = Settings.clockRadius * f.h
        val radii = floatArrayOf(0.94f, 0.98f, 1.02f, 1.06f)
        val black = BooleanArray(91); val bright = BooleanArray(91)
        var ringBlack = 0; var samples = 0
        for (k in 0..90) {
            val rad = Math.toRadians(k * 2.0)
            var nb = 0; var nl = 0
            for (m in radii) {
                val x = (cx + r0 * m * Math.cos(rad)).toInt().coerceIn(0, f.w - 1)
                val y = (cy - r0 * m * Math.sin(rad)).toInt().coerceIn(0, f.h - 1)
                val c = f.pixel(x, y)
                val sum = (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)
                if (sum < 110) nb++ else if (sum > 300) nl++
            }
            black[k] = nb >= 3; bright[k] = nl >= 2
            if (k in 10..80) { samples++; if (black[k]) ringBlack++ }
        }
        // Some modes colour half the ring, so only ~30% of it has to be black.
        return if (ringBlack * 100 >= samples * 30) ClockView(black, bright) else null
    }

    /**
     * Lullaby rod: a hand swings end to end over a half-ring (~0.6s per sweep, ~300 deg/s near the top);
     * tap while it's on a mark (Resistant: small marks) or zone (Quickening: half the ring).
     * The macro learns which parts of the ring are usually black: there, a bright patch is the hand.
     * The rest are the marks/zones, whatever colour they pulse. Because the hand is fast, it predicts
     * where the hand will be [clockLeadMs] from now and taps when that reaches the target.
     */
    private fun clock() {
        Settings.load(this)
        LogBook.d(TAG, "clock (profile: ${Settings.activeProfile(this) ?: "none"})")
        status("Lullaby")
        val t = tapper()
        val lead = Settings.clockLeadMs
        val mode = Settings.lullabyMode
        LogBook.d(REEL_TAG, "lullaby mode: $mode")
        val start = System.currentTimeMillis()
        var lastSeen = start
        val blackFrac = FloatArray(91) { 0.5f }   // how often each step is black (~0.5s memory)
        val hist = ArrayDeque<Pair<Long, Float>>()
        // Last time the whole hand was visible: (time, angle, speed in deg/ms). While a mark hides the
        // hand, only its edge shows, so its position is extrapolated from this instead.
        var goodT = 0L; var goodA = 0f; var goodV = 0f
        var lastTap = 0L; var lastLog = 0L
        while (running && !paused) {
            val v = withFrame { clockRead(it) }?.getOrNull()
            val now = System.currentTimeMillis()
            if (v == null) {
                if (now - lastSeen > 2500) break
                continue
            }
            lastSeen = now
            for (k in 0..90) blackFrac[k] = blackFrac[k] * 0.97f + (if (v.black[k]) 0.03f else 0f)
            if (now - start < 600) continue   // learning the ring

            // Targets: runs of steps that are rarely black. Small runs at the very ends are just where
            // the hand turns around (Resistant) - skipped unless "any mark"; big zones always count.
            val targets = ArrayList<Pair<Int, Int>>()
            val endMarks = ArrayList<Pair<Int, Int>>()
            val zone = BooleanArray(91)
            var st = -1
            for (k in 0..91) {
                val on = k <= 90 && blackFrac[k] < 0.3f
                if (on && st < 0) st = k
                if (!on && st >= 0) {
                    for (z in st until k) zone[z] = true
                    val lo = st * 2; val hi = (k - 1) * 2
                    val atEnd = lo <= 4 || hi >= 176
                    val big = hi - lo >= 30
                    // Resistant: the small top mark (the small end marks are where the hand turns).
                    // Quickening: the big light zone. Other modes: any mark except those end marks.
                    // Strengthening: one light zone at the top (~72-105 deg, 2026-12-02 recording); each pass
                    // through it adds progress speed (+19% -> +49%).
                    val use = when (mode) {
                        "resistant" -> !big && !atEnd
                        "quickening" -> big
                        // Fortuitous (video 2026-12-03): one big light zone from the right end to the top
                        // (0-95 deg); aimed 8 deg inside its top edge as the hand comes in, like Quickening.
                        "fortuitous" -> big
                        // Prismatic (video 2026-12-03, 4 rounds): ONLY the two end marks are light (~0-15 and
                        // ~165-180 deg); aimed at their centres as the hand comes to the end.
                        "prismatic" -> atEnd
                        "strengthening" -> !atEnd
                        else -> big || !atEnd
                    }
                    if (hi - lo >= 4 && use) targets += lo to hi
                    if (hi - lo >= 4 && atEnd) endMarks += lo to hi
                    st = -1
                }
            }
            // Serenity / unknown modes: if the dial has no marks but the two end ones (like Prismatic - a
            // friend says Serenity is a faster Prismatic; not seen), tap those. The hand speed is measured
            // each frame, so a faster hand is timed right too.
            if (mode !in KNOWN_LULLABY_MODES && targets.isEmpty()) targets += endMarks
            // Hand: a bright patch where the ring is normally black. Only trusted when the whole hand
            // shows (a few steps wide, not touching a mark/zone).
            val handSteps = (0..90).filter { blackFrac[it] > 0.6f && !v.black[it] && v.bright[it] }
            if (handSteps.size >= 3 && handSteps.last() - handSteps.first() <= 15 &&
                !zone[(handSteps.first() - 1).coerceAtLeast(0)] && !zone[(handSteps.last() + 1).coerceAtMost(90)]) {
                val a = (handSteps.first() + handSteps.last()).toFloat()   // centre, in degrees
                hist.addLast(now to a)
                while (hist.isNotEmpty() && now - hist.first().first > 100) hist.removeFirst()
                if (hist.size >= 3) {
                    // Speed = least-squares slope over the last 100ms (single steps are too jumpy).
                    val mt = hist.map { it.first - now }.average(); val ma = hist.map { it.second }.average()
                    var num = 0.0; var den = 0.0
                    for ((ht, ha) in hist) { val dt = (ht - now) - mt; num += dt * (ha - ma); den += dt * dt }
                    if (den > 0.0) { goodT = now; goodA = a; goodV = (num / den).toFloat() }
                }
            }
            // A dark scene can look like the dial's black ring: if no hand has been seen for a while
            // (or the round runs absurdly long), this isn't the minigame - stop.
            if (now - maxOf(start + 600, goodT) > Config.CLOCK_NO_HAND_MS || now - start > Config.CLOCK_MAX_MS) {
                LogBook.d(TAG, "clock: no hand seen / too long, stopping"); break
            }
            if (goodT == 0L || now - goodT > 200) continue
            val vel = goodV
            val a = goodA + vel * (now - goodT)   // where the hand is now (extrapolated if hidden)
            if (now - lastLog > 3000) { LogBook.d(REEL_TAG, "lullaby targets=$targets hand=$a"); lastLog = now }
            if (now - lastTap < 250) continue
            val pred = a + vel * lead
            for ((lo, hi) in targets) {
                // Small mark: aim at its centre. Big zone: aim a little inside the edge the hand meets.
                // Strengthening's zone is narrow (~33 deg = ~110 ms at the top): always aim at its centre.
                val aim = if (hi - lo < 30 || mode == "strengthening") (lo + hi) / 2f
                          else if (a < lo) lo + 8f else if (a > hi) hi - 8f else continue
                if ((aim - a) * vel > 0 && (a - aim) * (pred - aim) <= 0) {
                    t.tap(Settings.holdX, Settings.holdY)
                    lastTap = now
                    LogBook.d(REEL_TAG, "clock tap: hand=$a vel=${"%.3f".format(vel)} pred=$pred target=$lo-$hi")
                    break
                }
            }
        }
        LogBook.d(TAG, "clock done")
        afterCatch()
    }

    private val KNOWN_LULLABY_MODES = setOf("resistant", "quickening", "strengthening", "fortuitous", "prismatic")

    // ------------------------------------------------------------------ rhythm minigame

    private fun sum(c: Int) = (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)

    /** True if the 4-lane rhythm game is on screen: each lane's ring edges have that lane's colour. */
    private fun rhythmShowing(f: Frame): Boolean {
        val lanes = Settings.rhythmLanes
        if (lanes.isEmpty()) return false
        val y = (Settings.rhythmY * f.h).toInt().coerceIn(0, f.h - 1)
        val edge = (Config.RHYTHM_RING_EDGE * f.h).toInt()
        var hits = 0
        lanes.forEachIndexed { i, lx ->
            val cx = (lx * f.w).toInt()
            for (x in intArrayOf(cx - edge, cx + edge)) {
                val c = f.pixel(x.coerceIn(0, f.w - 1), y)
                // Each lane's ring has its own colour; extra lanes just need to be bright.
                val ok = Config.RHYTHM_RING_COLORS.getOrNull(i)
                    ?.let { matches(c, it, Config.RHYTHM_RING_TOLERANCE) }
                    ?: (sum(c) >= Config.RHYTHM_RING_MIN_BRIGHT)
                if (ok) hits++
            }
        }
        return hits >= lanes.size * 2 - 1  // allow one hidden edge
    }

    /**
     * Rhythm game: RhythmTracker follows the falling notes and says when each one reaches its ring;
     * each note is tapped once. Between frames, sleeps until a tap is due (frames come every ~16-33 ms).
     */
    private fun rhythm() {
        Settings.load(this)
        LogBook.d(TAG, "rhythm (profile: ${Settings.activeProfile(this) ?: "none"})")
        status("Rhythm")
        val t = tapper()
        val lanes = Settings.rhythmLanes
        val y = Settings.rhythmY
        val tracker = RhythmTracker(lanes, y, Config.RHYTHM_RING_COLORS, Settings.rhythmOffsetMs)
        var lastSeen = System.currentTimeMillis()
        // Lanes due but not tapped yet. Gestures can't overlap (stuck-pointer safety), so instead of
        // blocking while one is in progress, keep reading frames and send everything due in ONE
        // multi-finger tap as soon as the previous gesture is done. Lanes due within
        // RHYTHM_MERGE_NS go along too, so a chord isn't split by a few ms of detection jitter.
        val pending = LinkedHashSet<Int>()
        fun tap(due: List<Int>) {
            pending += due
            if (pending.isEmpty() || t.gestureBusy) return
            pending += tracker.dueNow(System.nanoTime() + Config.RHYTHM_MERGE_NS)
            val lanesNow = pending.toList(); pending.clear()
            t.tapMany(lanesNow.map { lanes[it] to y }, Config.RHYTHM_TAP_MS)
            if (Config.REEL_DEBUG_LOG) LogBook.d(REEL_TAG, "rhythm tap lanes=${lanesNow.joinToString(",")} (${tracker.lastInfo})")
        }
        while (running && !paused) {
            val showing = withFrame { f -> if (rhythmShowing(f)) { tap(tracker.update(f, System.nanoTime())); true } else false }
                ?.getOrNull() ?: break
            val now = System.currentTimeMillis()
            if (!showing) {
                if (now - lastSeen > Settings.lostMs) break
                continue
            }
            lastSeen = now
            // A note due before the next frame arrives: wait for it exactly, then tap.
            val next = tracker.nextDueNs()
            if (next != null) {
                val wait = next - System.nanoTime()
                if (wait in 1..Config.RHYTHM_WAIT_NS) { Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt()); tap(tracker.dueNow(System.nanoTime())) }
            }
        }
        LogBook.d(TAG, "rhythm done")
        afterCatch()
    }

    /**
     * Reel minigame. Holding accelerates the bar right, letting go accelerates it left, and it has
     * momentum. So this is "brake early" control: chase the fish at full power, but switch as soon
     * as the bar is moving fast enough that it would overshoot (its stopping distance, from how
     * hard it can brake, plus the distance covered during our reaction delay).
     */
    private fun reel() {
        Settings.load(this)
        LogBook.d(TAG, "reel (profile: ${Settings.activeProfile(this) ?: "none"})")
        status("Reeling")
        val t = tapper()
        val accelHold = Settings.accelHold.coerceAtLeast(0.01f)
        val accelRelease = Settings.accelRelease.coerceAtLeast(0.01f)
        val latency = Settings.latency
        val chaseNotes = Settings.noteChase
        val noteMemory = Settings.noteMemoryMs
        val chaseFrom = Settings.noteChaseFrom
        val noteFar = Settings.noteFarDistance
        val noteTop = Settings.noteTop
        val noteBottom = Settings.noteBottom
        val trackW = Settings.reelXEnd - Settings.reelXStart
        var lastNoteX = 0f; var lastNoteAt = Long.MIN_VALUE / 2
        val noteColors = Settings.noteColors
        var lastSeen = System.nanoTime()
        var frozenFish = -1f; var frozenBar = -1f; var frozenSince = System.nanoTime()
        var prevBar = Float.NaN; var prevT = 0L; var vel = 0f
        val pulse = if (Settings.reelPulse) PulseReel(accelHold, accelRelease, latency, Settings.pulseKp, Settings.pulseKd,
            Settings.pulseMinMs, Settings.reelXStart, Settings.reelXEnd) else null
        // barTracking=smart: follow the bar with BarTracker (not for Stellarwave's see-through fish).
        val tracker = if (Settings.smartBar && !Settings.fishByContrast)
            BarTracker(Settings.reelXStart, Settings.reelXEnd, accelHold, accelRelease, latency) else null
        var lastHold = false
        var hotbarFrames = 0
        val reelStart = System.nanoTime()
        ReelReader.resetFish()
        // Blade Of Glorp: park the bar on the fish during the laser warning, ride out the strike.
        val laser = if (Settings.laserPark) LaserWatch() else null
        // Oppressor: steer onto the projectile's marker and tap TAP HERE just before it lands.
        val parry = if (Settings.parry) ParryWatch(Settings.parryDelayMs) else null
        var parryTapNow = false
        // Record Breaker: tap the record as its marker reaches the yellow.
        val record = if (Settings.recordCheck) RecordWatch(Settings.recordLeadMs) else null
        var recordTapNow = false
        // MiguRod (mastery): dodge Chimera's Wrath slashes, tap the counterattack meter on its centre.
        val migu = if (Settings.miguWatch) MiguWatch(Settings.reelXStart, Settings.reelXEnd, Settings.miguLeadMs) else null
        var miguTapNow = false
        // Maelstrom: hold until its charge meter is nearly full, then let go with the fish in the bar (+15%).
        val charge = if (Settings.chargeRelease) ChargeWatch(Settings.chargeLeadMs) else null
        var chargeWant: Boolean? = null
        var miguLog = ""
        var recordShowing = false
        // Noiseform: steer the bar onto the zone shaped like the flashing warning before the beam strikes.
        val zone = if (Settings.zones) ZoneWatch(Settings.reelY, Settings.reelXStart, Settings.reelXEnd) else null
        var zoneLog = ""
        // Dreambreaker: from 40% progress the input is inverted (and normal again below) - press the other way.
        val flipAt = Settings.flipAtProgress
        var flipped = false
        var flipVotes = 0      // frames in a row disagreeing with `flipped` (2 = switch)
        val zoneEnds: ((Pixels, Float) -> Float?)? = zone?.let { z -> { f, pred -> z.readEnds(f, pred) } }
        val flash = FlashWatch()
        var holdBlockedUntil = 0L
        var lastPhase = LaserWatch.Phase.NONE
        var rec: ReelRecorder? = null; var recTried = false
        try {
            while (running && !paused) {
                val (r0, noteX, hotbar) = withFrame { f ->
                    val frameNs = System.nanoTime()
                    if (!recTried) { recTried = true; rec = ReelRecorder.startIfOn(this, f.w, f.h) }
                    rec?.frame(f, frameNs, lastHold)
                    val strike = laser?.update(f, frameNs) == LaserWatch.Phase.STRIKE
                    if (parry?.update(f, frameNs) == true) parryTapNow = true
                    if (record?.update(f, frameNs) == true) recordTapNow = true
                    if (migu?.update(f, frameNs) == true) miguTapNow = true
                    zone?.update(f, frameNs)
                    // Oppressor: around a projectile the bar turns dark (unreadable) - coast on the prediction.
                    val parrying = parry?.active == true
                    // Noiseform: zones and icons on the track break up the bar's reading - coast too.
                    val zoning = zone?.target != null
                    tracker?.let {
                        it.gapMs = if (zoning) ZoneWatch.GAP_MS else if (strike) LaserWatch.GAP_MS else if (parrying) ParryWatch.GAP_MS else BarTracker.GAP_MS
                        it.freezeWidth = strike || parrying || zoning
                        it.altRead = if (zoning) zoneEnds else null
                    }
                    // Whole-screen flashes (slashes): read blind, coasting on the prediction.
                    val blind = flash.update(f, frameNs)
                    tracker?.blind = blind
                    val reel = if (tracker != null) tracker.update(f, frameNs, lastHold) else if (blind) null else ReelReader.read(f)
                    if (flipAt > 0f && !blind) {
                        val p = ReelReader.progress(f)
                        // a little margin each way so it doesn't flicker right at the threshold
                        val want = p?.let { if (flipped) it >= flipAt - 0.02f else it >= flipAt + 0.01f }
                        if (want != null && want != flipped) { if (++flipVotes >= 2) { flipped = want; flipVotes = 0; LogBook.d(TAG, "controls ${if (want) "inverted" else "normal"} (progress %.2f)".format(p)) } }
                        else flipVotes = 0
                    }
                    chargeWant = if (charge != null && reel != null) charge.step(f, frameNs, reel.fish, reel.bar, reel.barWidth) else null
                    Triple(reel, if (chaseNotes && reel != null) findNote(f, reel.fish, noteColors) else null,
                        hotbarBack(f))
                }?.getOrNull() ?: break
                val now = System.nanoTime()
                val r = r0
                if (parryTapNow) {
                    // One finger: let go, then one short tap inside TAP HERE (like the user: 85-115 ms, between presses).
                    // Before the "no reading" skip: the bar turns dark (unreadable) right around a projectile.
                    parryTapNow = false
                    LogBook.d(TAG, "parry: tap (marker %.3f w %.3f)".format(parry?.target ?: -1f, parry?.markerW ?: 0f))
                    t.setHolding(false, Settings.holdX, Settings.holdY)
                    t.hold(ParryWatch.TAP_X, ParryWatch.TAP_Y, ParryWatch.TAP_MS)
                    lastHold = false
                    holdBlockedUntil = now + (ParryWatch.TAP_MS + 30) * 1_000_000L
                }
                if (zone != null) {
                    val key = if (!zone.active) "" else "${zone.kind}/${zone.zones != null}"
                    if (key != zoneLog) {
                        LogBook.d(TAG, when {
                            key.isEmpty() -> "zones: over"
                            zone.zones == null -> "zones: warning ${zone.kind}"
                            else -> zone.zones!!.let { z -> "zones: ▲%.3f □%.3f ●%.3f -> %.3f".format(z[0], z[1], z[2], zone.target ?: -1f) }
                        })
                        zoneLog = key
                    }
                }
                if (record != null && record.showing != recordShowing) { recordShowing = record.showing; LogBook.d(TAG, "record: ${if (recordShowing) "showing" else "gone"}") }
                if (miguTapNow) {
                    // One finger: let go, then one short tap inside the TAP box (steering presses are off it, bottom left).
                    miguTapNow = false
                    LogBook.d(TAG, "migu: counterattack tap (line at %.3f)".format(migu?.cursorX ?: -1f))
                    t.setHolding(false, Settings.holdX, Settings.holdY)
                    t.hold(MiguWatch.TAP_X, MiguWatch.TAP_Y, MiguWatch.TAP_MS)
                    lastHold = false
                    holdBlockedUntil = now + (MiguWatch.TAP_MS + 30) * 1_000_000L
                }
                if (migu != null) {
                    val xs = migu.markXs; val key = "${xs.size}"
                    if (key != miguLog) { if (xs.isNotEmpty()) LogBook.d(TAG, "migu: marks " + xs.joinToString(" ") { "%.3f".format(it) }); miguLog = key }
                }
                if (recordTapNow) {
                    // One finger: let go, then one short tap on the record (steering presses are off it, bottom left).
                    recordTapNow = false
                    LogBook.d(TAG, "record: tap")
                    t.setHolding(false, Settings.holdX, Settings.holdY)
                    t.hold(RecordWatch.TAP_X, RecordWatch.TAP_Y, RecordWatch.TAP_MS)
                    lastHold = false
                    holdBlockedUntil = now + (RecordWatch.TAP_MS + 30) * 1_000_000L
                }
                // The hotbar is back = the reel closed (it's hidden during every minigame): stop now. With no reading,
                // 2 frames; even WITH a "reading" after 6 (~0.1 s): in a bright scene something can pass as a bar
                // after the catch, and the reel then never ended - the macro just stood there (user, 2026-12-07).
                if (hotbar) hotbarFrames++ else hotbarFrames = 0
                if (hotbarFrames >= (if (r == null) 2 else Config.HOTBAR_BACK_FRAMES_READING)) { LogBook.d(TAG, "reel over: hotbar back"); break }
                if ((now - reelStart) / 1_000_000 > Config.REEL_MAX_MS) { LogBook.d(TAG, "reel over: too long, moving on"); break }
                if (r == null) {
                    // Lost the bar: the reel is over only once the hotbar is back too (it's hidden during every
                    // reel). Oppressor's bar goes dark/stunned after a MISS for 2 s: the macro ended reels ~4.5 s
                    // early and cast into the running reel (opp_macro3, 2026-12-07). Without the hotbar, a cap.
                    val lost = (now - lastSeen) / 1_000_000
                    if (lost > Settings.lostMs && (hotbar || lost > Config.REEL_LOST_NO_HOTBAR_MS)) break
                    continue
                }
                // Nothing moved for a long time = a still picture that looks like a reel: stop.
                if (abs(r.fish - frozenFish) > 0.0005f || abs(r.bar - frozenBar) > 0.0005f) {
                    frozenFish = r.fish; frozenBar = r.bar; frozenSince = now
                } else if ((now - frozenSince) / 1_000_000 > Config.REEL_FROZEN_MS) {
                    LogBook.d(TAG, "reel: reading frozen, stopping"); break
                }
                lastSeen = now
                // Target: a falling note once it's close enough (note-catching rods), otherwise the fish.
                // A note counts once it has fallen `noteChaseFrom` of the way down; notes far from the
                // bar count from half that, so the bar has time to get there.
                if (noteX != null) {
                    val (nx, ny) = noteX
                    val fallen = ((ny - noteTop) / (noteBottom - noteTop)).coerceIn(0f, 1f)
                    val far = abs(nx - r.bar) > noteFar * trackW
                    if (fallen >= if (far) chaseFrom / 2 else chaseFrom) { lastNoteX = nx; lastNoteAt = now }
                }
                val chasing = chaseNotes && (now - lastNoteAt) / 1_000_000 <= noteMemory
                val dodge = migu?.dodgeTarget(r.fish, r.barWidth, now)
                val fishX = zone?.target ?: parry?.target ?: dodge ?: if (chasing) lastNoteX else r.fish
                val barX = r.bar
                if (!prevBar.isNaN()) {
                    val dt = (now - prevT) / 1e9f
                    if (dt > 0f) vel += Settings.velSmooth * ((barX - prevBar) / dt - vel)
                }
                prevBar = barX; prevT = now

                val e = fishX - (barX + Settings.bias)   // + = fish is to the right
                val bangHold = bangHold(e, vel, accelHold, accelRelease, latency)
                val phase = laser?.phase ?: LaserWatch.Phase.NONE
                if (phase != lastPhase) { LogBook.d(TAG, "laser: $phase"); lastPhase = phase }
                val pulsed = if (pulse != null) pulse.step(now, barX, vel, fishX - Settings.bias, r.barWidth, bangHold,
                    park = phase == LaserWatch.Phase.WARNING || parry?.active == true || zone?.target != null,
                    // Requiem: each press/release with the fish on the bar = +5% progress -> switch fast there
                    bonusMs = if (Settings.inputBonus && abs(e) < r.barWidth * 0.45f) Settings.inputBonusMs else 0L) else bangHold
                val hold = chargeWant ?: pulsed
                if (chargeWant == false && charge != null) LogBook.d(TAG, "charge: let go at %.2f (releases %d)".format(charge.fill, charge.releases))
                if (now >= holdBlockedUntil) {
                    // lastHold stays the intended push (right = true): the tracker's physics and PulseReel think in that.
                    t.setHolding(if (flipped) !hold else hold, Settings.holdX, Settings.holdY)
                    lastHold = hold
                }
                if (Config.REEL_DEBUG_LOG) LogBook.d(REEL_TAG,
                    "fish=%.3f note=%s bar=%.3f w=%.3f vel=%.3f e=%.3f hold=%b%s".format(
                        r.fish, noteX?.let { "%.3f@%.2f".format(it.first, it.second) } ?: "-", barX, r.barWidth, vel, e, hold,
                        (pulse?.let { " mode=${if (it.hover) "hover" else "chase"} duty=%.2f".format(it.duty) } ?: "") +
                        (if (phase != LaserWatch.Phase.NONE) " laser=$phase" else "") +
                        (zone?.target?.let { " zone=${zone.kind} target=%.3f".format(it) } ?: "") +
                        (if (flipped) " flipped" else "") +
                        (charge?.let { " charge=%.2f%s".format(it.fill, if (it.charging) " charging" else "") } ?: "") +
                        (if (parry?.active == true) " parry target=%.3f w=%.3f ball=%.2f".format(parry.target ?: -1f, parry.markerW, parry.ballBottom) else "") +
                        (tracker?.let { " " + it.info } ?: "")))
            }
        } finally {
            t.setHolding(false, Settings.holdX, Settings.holdY)
            rec?.close()
        }
        LogBook.d(TAG, "reel done")
        afterCatch()
    }

    /**
     * Brake-early hold decision (the "Hold & release" rule), also the fallback inside PulseReel.
     * Fish right: chase, but let go early if releasing couldn't stop the bar before overshooting.
     * Fish left: let go, but hold early to brake if the bar is sliding left too fast.
     */
    private fun bangHold(e: Float, vel: Float, accelHold: Float, accelRelease: Float, latency: Float): Boolean =
        if (e > 0) e > (if (vel > 0) vel * vel / (2 * accelRelease) + vel * latency else 0f)
        else -e <= (if (vel < 0) vel * vel / (2 * accelHold) - vel * latency else 0f)

    /**
     * Two-bar minigame (Bellona's Waraxe): two reel bars side by side, each pushed right while ITS half
     * of the screen is pressed (recording + touch log, 2026-12-02, tune/waraxe/). Each bar gets its own
     * steady-pulse controller; the two fingers go through TwoFingerHold, which never cancels a gesture
     * with 2 fingers down (the stuck-touch cause). Touch is checked after every round.
     */
    private fun dual() {
        Settings.load(this)
        LogBook.d(TAG, "two bars (profile: ${Settings.activeProfile(this) ?: "none"})")
        ReelReader.resetFish()
        status("Two bars")
        val svc = TapService.instance ?: return
        val tr = Settings.dualTracks
        if (tr.size != 4) { LogBook.d(TAG, "two bars: need 4 track ends, got $tr"); return }
        val accelHold = Settings.accelHold.coerceAtLeast(0.01f); val accelRelease = Settings.accelRelease.coerceAtLeast(0.01f)
        val latency = Settings.latency
        val fingers = TwoFingerHold(svc, Config.DUAL_HOLD_LX to Config.DUAL_HOLD_Y, Config.DUAL_HOLD_RX to Config.DUAL_HOLD_Y)
        val ranges = listOf(tr[0] to tr[1], tr[2] to tr[3])
        val pulses = ranges.map { (a, b) -> PulseReel(accelHold, accelRelease, latency, Settings.pulseKp, Settings.pulseKd, Settings.pulseMinMs, a, b) }
        val prevBar = FloatArray(2) { Float.NaN }; val prevT = LongArray(2); val vel = FloatArray(2)
        val hold = BooleanArray(2)
        var lastSeen = System.nanoTime()
        try {
            while (running && !paused) {
                val reels = withFrame { f -> ranges.map { (a, b) -> ReelReader.read(f, a, b) } }?.getOrNull() ?: break
                val now = System.nanoTime()
                if (reels.all { it == null }) {
                    if ((now - lastSeen) / 1_000_000 > Settings.lostMs) break
                    continue
                }
                lastSeen = now
                for (i in 0..1) {
                    val r = reels[i]
                    if (r == null) { hold[i] = false; prevBar[i] = Float.NaN; continue }
                    if (!prevBar[i].isNaN()) {
                        val dt = (now - prevT[i]) / 1e9f
                        if (dt > 0f) vel[i] += Settings.velSmooth * ((r.bar - prevBar[i]) / dt - vel[i])
                    }
                    prevBar[i] = r.bar; prevT[i] = now
                    val e = r.fish - (r.bar + Settings.bias)
                    val bang = bangHold(e, vel[i], accelHold, accelRelease, latency)
                    hold[i] = pulses[i].step(now, r.bar, vel[i], r.fish - Settings.bias, r.barWidth, bang)
                }
                fingers.set(hold[0], hold[1])
                if (Config.REEL_DEBUG_LOG) LogBook.d(REEL_TAG, "dual L=%s R=%s hold=%b,%b".format(
                    reels[0]?.let { "fish %.3f bar %.3f".format(it.fish, it.bar) } ?: "-",
                    reels[1]?.let { "fish %.3f bar %.3f".format(it.fish, it.bar) } ?: "-", hold[0], hold[1]))
            }
        } finally {
            // Wait until both fingers are really up before any other gesture (the touch check below).
            if (!fingers.releaseAndWait(Config.DUAL_RELEASE_WAIT_MS)) LogBook.d(TAG, "two bars: fingers not confirmed up in time")
        }
        LogBook.d(TAG, "two bars done")
        if (running && !ensureTouchWorks("after a two-bar round")) return
        afterCatch()
    }

    /**
     * "Steady pulses" reel style. Plain hold/release can't keep the bar still: it is always speeding
     * up one way or the other, and with the game's ~0.1 s delay it swings around the fish. Holding
     * for a fraction of the time (duty) gives an in-between push, so near the fish the bar can hover.
     *  - Predict where the bar will be once the presses already sent take effect (latency ahead).
     *  - Wanted acceleration = kp * distance to fish - kd * speed, turned into a duty, then into
     *    hold/release pulses no shorter than [minMs].
     *  - Far from the fish (or about to overshoot by a lot) it uses the normal brake-early chase.
     * Tuned offline in tune/reel_sim.py against logged reels.
     */
    private class PulseReel(val aHold: Float, val aRel: Float, val lat: Float, val kp: Float, val kd: Float,
                            minMs: Long, val x0: Float, val x1: Float) {
        private val minNs = minMs * 1_000_000
        private val sent = ArrayDeque<Pair<Long, Boolean>>()   // (time, hold) of every change we made
        private var out = false
        private var changedAt = 0L
        private var acc = 0f   // sigma-delta: seconds of hold owed (+) or overpaid (-)
        private var lastNow = 0L
        var hover = false; private set
        var duty = 0f; private set

        private fun heldAt(time: Long): Boolean {
            var h = false
            for ((t, v) in sent) if (t <= time) h = v else break
            return h
        }

        /** [park] = Glorp's laser warning: damp harder and stay in hover, so the bar sits still on the fish. */
        fun step(now: Long, bar: Float, vel: Float, fish: Float, barW: Float, bangHold: Boolean,
                 park: Boolean = false, bonusMs: Long = 0L): Boolean {
            val latNs = (lat * 1e9f).toLong()
            while (sent.size > 1 && sent[1].first < now - latNs - 50_000_000) sent.removeFirst()
            // Forward-predict over the presses still "in flight".
            var p = bar; var v = vel
            val stepNs = 5_000_000L; val dt = stepNs / 1e9f
            var tt = now - latNs
            while (tt < now) {
                val a = if (heldAt(tt)) aHold else -aRel
                p += v * dt + 0.5f * a * dt * dt; v += a * dt; tt += stepNs
            }
            // The bar centre can't pass the track ends. (On a reel's first frames the bar can read
            // wider than the track, so the range can be empty - then just use the middle.)
            val lo = x0 + barW / 2; val hi = x1 - barW / 2
            p = if (lo <= hi) p.coerceIn(lo, hi) else (x0 + x1) / 2
            val e = fish - p
            val stop = abs(v) * v / (2 * (if (v > 0) aRel else aHold))
            hover = abs(e - stop) <= (if (park) 0.5f else 0.25f) * barW * (if (hover) 1f else 0.8f)
            val frameDt = if (lastNow == 0L) 0.017f else ((now - lastNow) / 1e9f).coerceIn(0.001f, 0.1f)
            lastNow = now
            val want = if (!hover) {
                acc = 0f; duty = if (bangHold) 1f else 0f
                bangHold
            } else {
                val kdNow = if (park) kd * LaserWatch.PARK_KD else kd
                duty = ((kp * e - kdNow * v + aRel) / (aHold + aRel)).coerceIn(0f, 1f)
                acc = (acc + (duty - (if (out) 1f else 0f)) * frameDt).coerceIn(-0.025f, 0.025f)
                acc > 0f
            }
            if (bonusMs > 0 && hover) {
                // Fast taps (Requiem): press for duty*2*bonusMs, release for the rest, so ~1 switch per bonusMs
                // while the hold/release balance still steers the bar.
                val period = 2 * bonusMs * 1_000_000L
                val len = if (out) (duty * period).toLong() else ((1f - duty) * period).toLong()
                if (now - changedAt >= maxOf(len, Config.BONUS_MIN_MS * 1_000_000L)) { out = !out; changedAt = now; sent.addLast(now to out); acc = 0f }
                return out
            }
            if (want != out && now - changedAt >= minNs) {
                out = want; changedAt = now; sent.addLast(now to out)
            }
            return out
        }
    }

    private fun status(text: String) { TapService.instance?.setStatus(text) }

    companion object {
        @Volatile var instance: MacroService? = null
        const val ACTION_STOP = "dev.fischmacro.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val EXTRA_START_PAUSED = "startPaused"
        private const val TAG = "FischMacro"
        internal const val REEL_TAG = "FischReel"
    }
}
