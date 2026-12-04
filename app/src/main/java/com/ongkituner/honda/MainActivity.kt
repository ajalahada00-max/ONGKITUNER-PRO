package com.ongkituner.honda

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : AppCompatActivity() {

    private val ACTION_USB_PERMISSION = "com.ongkituner.honda.USB_PERMISSION"
    private lateinit var usbManager: UsbManager
    private var klineManager: HondaKlineManager? = null

    private lateinit var tvStatus: TextView
    private lateinit var tvBikeBadge: TextView
    private lateinit var tvPartSub: TextView
    private lateinit var statusDot: View

    private lateinit var tachoGauge: LuxuryTachoView
    private lateinit var afrWaveView: LiveWaveformView

    private lateinit var cardRpm: TelemetryCard
    private lateinit var cardTpsDeg: TelemetryCard
    private lateinit var cardTpsVolt: TelemetryCard
    private lateinit var cardAfr: TelemetryCard
    private lateinit var cardFuelTrim: TelemetryCard
    private lateinit var cardO2Volt: TelemetryCard
    private lateinit var cardEct: TelemetryCard
    private lateinit var cardIat: TelemetryCard
    private lateinit var cardMap: TelemetryCard
    private lateinit var cardBatt: TelemetryCard
    private lateinit var cardIgn: TelemetryCard
    private lateinit var cardInj: TelemetryCard
    private lateinit var tvLog: TextView
    private lateinit var tvCsvFooter: TextView

    private var maxRpm = 0
    private var maxTpsDeg = 0.0
    private var minTpsVolt = 9.99
    private var maxTpsVolt = 0.0
    private var minAfr = 99.9
    private var maxAfr = 0.0
    private var minFt = 99.9
    private var maxFt = -99.9
    private var maxO2Volt = 0.0
    private var maxEct = -99
    private var maxIat = -99
    private var minMap = 999
    private var maxMap = 0
    private var minBatt = 99.9
    private var maxBatt = 0.0
    private var maxIgn = -99.9
    private var maxInj = 0.0

    private var isRecording = false
    private val csvBuffer = StringBuilder()
    private lateinit var btnRecCsv: Button

    private lateinit var viewLive: LinearLayout
    private lateinit var viewDiag: LinearLayout
    private lateinit var btnTab1: Button
    private lateinit var btnTab2: Button
    private lateinit var tvDtcCurrent: TextView
    private lateinit var tvDtcHistory: TextView
    private lateinit var tvModeStatus: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var isPolling = false

    data class TelemetryCard(
        val container: LinearLayout,
        val tvValue: TextView,
        val tvPeak: TextView
    )

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (ACTION_USB_PERMISSION == intent.action) {
                synchronized(this) {
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
                        connectToFtdi(device)
                    } else {
                        updateConnectionBadge("IZIN USB DITOLAK", "#FF5252")
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveFullscreen()

        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            runOnUiThread {
                tvLog.text = "ERROR: ${throwable.message}"
            }
        }

        buildGt3LuxuryUi()

        try {
            usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
            val filter = IntentFilter(ACTION_USB_PERMISSION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(usbReceiver, filter)
            }
        } catch (e: Exception) {
            tvLog.text = "Init Error: ${e.message}"
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen()
    }

    private fun enableImmersiveFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                )
        }
    }

    private fun buildGt3LuxuryUi() {
        val screenH = resources.displayMetrics.heightPixels
        val gaugeHeight = (screenH * 0.25f).toInt().coerceIn(390, 520)
        val waveHeight = (screenH * 0.068f).toInt().coerceIn(95, 140)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#04060A"), Color.parseColor("#0A0F1A"), Color.parseColor("#05070C"))
            )
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 22, 18, 20)
        }

        val clusterPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createLuxuryBox("#0B101B", "#121A2B", "#D4AF37", 2)
            setPadding(16, 14, 16, 14)
        }

        val brandTitle = TextView(this).apply {
            text = "ONGKITUNER PRO"
            textSize = 21f
            letterSpacing = 0.12f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(Color.parseColor("#F5D061"))
            gravity = Gravity.CENTER
        }
        clusterPanel.addView(brandTitle)

        tvPartSub = TextView(this).apply {
            text = "HONDA PGM-FI DIAGNOSTIC & TELEMETRY"
            textSize = 10f
            letterSpacing = 0.08f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
        }
        clusterPanel.addView(tvPartSub)

        val badgeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 4)
        }

        val statusPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = createPillDrawable("#101827", "#334155")
            setPadding(14, 6, 14, 6)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = 10 }
        }
        statusDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#F59E0B"))
            }
            layoutParams = LinearLayout.LayoutParams(14, 14).apply { marginEnd = 8 }
        }
        tvStatus = TextView(this).apply {
            text = "STANDBY • COLOK OTG"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#E2E8F0"))
        }
        statusPill.addView(statusDot)
        statusPill.addView(tvStatus)

        tvBikeBadge = TextView(this).apply {
            text = "ECU AUTO-DETECT"
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F5D061"))
            background = createPillDrawable("#1A160B", "#D4AF37")
            setPadding(14, 6, 14, 6)
        }

        badgeRow.addView(statusPill)
        badgeRow.addView(tvBikeBadge)
        clusterPanel.addView(badgeRow)

        tachoGauge = LuxuryTachoView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, gaugeHeight
            )
        }
        clusterPanel.addView(tachoGauge)

        val waveTitle = TextView(this).apply {
            text = "LIVE AFR & O2 OSCILLOSCOPE"
            textSize = 9.5f
            letterSpacing = 0.08f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            setPadding(0, 2, 0, 4)
        }
        clusterPanel.addView(waveTitle)

        afrWaveView = LiveWaveformView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, waveHeight
            )
        }
        clusterPanel.addView(afrWaveView)

        root.addView(clusterPanel)

        val actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 10)
        }

        val btnConnect = Button(this).apply {
            text = "CONNECT ECU"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            background = createPillDrawable("#0B2922", "#34D399")
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, 88, 1.2f).apply { marginEnd = 8 }
            setOnClickListener { requestFtdiConnection() }
        }

        val btnResetPeak = Button(this).apply {
            text = "RESET PEAK"
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            background = createPillDrawable("#111827", "#D4AF37")
            setTextColor(Color.parseColor("#F5D061"))
            layoutParams = LinearLayout.LayoutParams(0, 88, 1f).apply { marginEnd = 8 }
            setOnClickListener { resetPeakHold() }
        }

        btnRecCsv = Button(this).apply {
            text = "● REC CSV"
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            background = createPillDrawable("#1F1115", "#F87171")
            setTextColor(Color.parseColor("#FCA5A5"))
            layoutParams = LinearLayout.LayoutParams(0, 88, 1f)
            setOnClickListener { toggleCsvRecording() }
        }

        actionBar.addView(btnConnect)
        actionBar.addView(btnResetPeak)
        actionBar.addView(btnRecCsv)
        root.addView(actionBar)

        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = createLuxuryBox("#0A0F1A", "#0A0F1A", "#D4AF37", 1)
            setPadding(4, 4, 4, 4)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 12 }
        }
        btnTab1 = Button(this).apply {
            text = "LIVE TELEMETRY"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, 80, 1f).apply { marginEnd = 4 }
            setOnClickListener { switchTab(0) }
        }
        btnTab2 = Button(this).apply {
            text = "DIAGNOSTIC & DTC"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, 80, 1f)
            setOnClickListener { switchTab(1) }
        }
        tabBar.addView(btnTab1)
        tabBar.addView(btnTab2)
        root.addView(tabBar)
        styleActiveTab(0)

        viewLive = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        val row1 = createGridRow()
        cardRpm = addCompactCard(row1, "ENGINE RPM", "0", "RPM", "Std: 1300-1500")
        cardTpsDeg = addCompactCard(row1, "THROTTLE ANGLE", "0.0°", "", "Std: 0.0°")
        cardTpsVolt = addCompactCard(row1, "TPS VOLTAGE", "0.00", "V", "Std: 0.41-0.57 V")
        viewLive.addView(row1)

        val row2 = createGridRow()
        cardAfr = addCompactCard(row2, "AFR ESTIMATE", "14.7", ":1", "Std: 14.2-14.8")
        cardFuelTrim = addCompactCard(row2, "FUEL TRIM (FT)", "0.0", "%", "Std: -10% s/d +10%")
        cardO2Volt = addCompactCard(row2, "O2 SENSOR", "0.00", "V", "Std: 0.10-0.90 V")
        viewLive.addView(row2)

        val row3 = createGridRow()
        cardEct = addCompactCard(row3, "ENGINE TEMP", "0", "°C", "Std: 75-105 °C")
        cardIat = addCompactCard(row3, "INTAKE AIR", "0", "°C", "Std: 25-55 °C")
        cardMap = addCompactCard(row3, "MANIFOLD (MAP)", "0", "kPa", "Idle: 28-42")
        viewLive.addView(row3)

        val row4 = createGridRow()
        cardBatt = addCompactCard(row4, "BATTERY VOLT", "0.0", "V", "Std: 12.2-14.8 V")
        cardIgn = addCompactCard(row4, "IGNITION ADV", "0.0°", "", "Std: 10-15° BTDC")
        cardInj = addCompactCard(row4, "INJECTOR PULSE", "0.0", "ms", "Std: 1.8-2.8 ms")
        viewLive.addView(row4)

        root.addView(viewLive)

        viewDiag = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        val lpDiag = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 12 }

        tvModeStatus = TextView(this).apply {
            text = "IDENTITAS MOTOR: Menunggu koneksi...\n• Setting Altitude: -\n• O2 Feedback: -\n• DLC / MIL Line: -"
            textSize = 12.5f
            setTextColor(Color.parseColor("#E2E8F0"))
            background = createLuxuryBox("#0B101B", "#121A2B", "#D4AF37", 2)
            setPadding(20, 18, 20, 18)
        }
        viewDiag.addView(tvModeStatus)

        val btnScanDtc = Button(this).apply {
            text = "SCAN DTC (CURRENT & HISTORY)"
            setTypeface(null, Typeface.BOLD)
            background = createPillDrawable("#0284C7", "#38BDF8")
            setTextColor(Color.WHITE)
            setOnClickListener { runDiagnosticScan() }
        }
        viewDiag.addView(btnScanDtc, lpDiag)

        tvDtcCurrent = TextView(this).apply {
            text = "CURRENT DTC (KERUSAKAN AKTIF):\nBelum dipindai."
            textSize = 12.5f
            setTextColor(Color.WHITE)
            background = createLuxuryBox("#0B101B", "#121A2B", "#334155", 2)
            setPadding(20, 18, 20, 18)
        }
        viewDiag.addView(tvDtcCurrent, lpDiag)

        tvDtcHistory = TextView(this).apply {
            text = "HISTORY DTC (MEMORI TERSIMPAN):\nBelum dipindai."
            textSize = 12.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            background = createLuxuryBox("#0B101B", "#121A2B", "#334155", 2)
            setPadding(20, 18, 20, 18)
        }
        viewDiag.addView(tvDtcHistory, lpDiag)

        val btnClearDtc = Button(this).apply {
            text = "CLEAR DTC & RESET ECM"
            setTypeface(null, Typeface.BOLD)
            background = createPillDrawable("#B91C1C", "#F87171")
            setTextColor(Color.WHITE)
            setOnClickListener {
                val wasPolling = isPolling
                isPolling = false
                handler.postDelayed({
                    val ok = klineManager?.clearDtc() ?: false
                    tvDtcCurrent.text = if (ok) {
                        "RESET ECM BERHASIL:\nSeluruh histori DTC dihapus & adaptasi TPS/IACV di-reset."
                    } else {
                        "Gagal Reset ECM. Pastikan kontak ON & ECU terhubung."
                    }
                    tvDtcHistory.text = "HISTORY DTC (MEMORI TERSIMPAN):\nKosong (0 Kode)."
                    if (wasPolling) startLivePolling()
                }, 150)
            }
        }
        viewDiag.addView(btnClearDtc, lpDiag)

        root.addView(viewDiag)

        val footerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(4, 10, 4, 0)
        }
        tvLog = TextView(this).apply {
            text = "RAW HEX: Menunggu DLC..."
            textSize = 9.5f
            setTypeface(Typeface.MONOSPACE, Typeface.NORMAL)
            setTextColor(Color.parseColor("#64748B"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f)
        }
        tvCsvFooter = TextView(this).apply {
            text = "CSV: Siap"
            textSize = 9.5f
            setTypeface(Typeface.MONOSPACE, Typeface.NORMAL)
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        footerRow.addView(tvLog)
        footerRow.addView(tvCsvFooter)
        root.addView(footerRow)

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun updateConnectionBadge(text: String, hexColor: String) {
        tvStatus.text = text
        val c = Color.parseColor(hexColor)
        tvStatus.setTextColor(c)
        (statusDot.background as? GradientDrawable)?.setColor(c)
    }

    private fun createLuxuryBox(topHex: String, botHex: String, strokeHex: String, strokePx: Int): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor(topHex), Color.parseColor(botHex))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 16f
            setStroke(strokePx, Color.parseColor(strokeHex))
        }
    }

    private fun createPillDrawable(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 50f
            setColor(Color.parseColor(fillHex))
            setStroke(2, Color.parseColor(strokeHex))
        }
    }

    private fun styleActiveTab(index: Int) {
        if (index == 0) {
            btnTab1.background = createLuxuryBox("#D4AF37", "#B59226", "#FDE68A", 1)
            btnTab1.setTextColor(Color.parseColor("#080B12"))
            btnTab2.background = createLuxuryBox("#0A0F1A", "#0A0F1A", "#0A0F1A", 0)
            btnTab2.setTextColor(Color.parseColor("#94A3B8"))
        } else {
            btnTab2.background = createLuxuryBox("#D4AF37", "#B59226", "#FDE68A", 1)
            btnTab2.setTextColor(Color.parseColor("#080B12"))
            btnTab1.background = createLuxuryBox("#0A0F1A", "#0A0F1A", "#0A0F1A", 0)
            btnTab1.setTextColor(Color.parseColor("#94A3B8"))
        }
    }

    private fun addCompactCard(row: LinearLayout, label: String, initVal: String, unit: String, stdRange: String): TelemetryCard {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            background = createLuxuryBox("#0E1524", "#080C14", "#283548", 2)
            setPadding(12, 10, 12, 10)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                marginEnd = 6
            }
        }

        val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val lbl = TextView(this).apply {
            text = label
            textSize = 7.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#CBD5E1"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val peakTv = TextView(this).apply {
            text = "MAX -"
            textSize = 7.5f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.parseColor("#F59E0B"))
            gravity = Gravity.END
        }
        topRow.addView(lbl)
        topRow.addView(peakTv)

        val valRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(0, 3, 0, 3)
        }
        val valTv = TextView(this).apply {
            text = initVal
            textSize = 19.5f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(Color.parseColor("#F5D061"))
        }
        val unitTv = TextView(this).apply {
            text = if (unit.isNotEmpty()) " $unit" else ""
            textSize = 9.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#94A3B8"))
        }
        valRow.addView(valTv)
        valRow.addView(unitTv)

        val stdTv = TextView(this).apply {
            text = stdRange
            textSize = 8f
            setTextColor(Color.parseColor("#38BDF8"))
        }

        card.addView(topRow)
        card.addView(valRow)
        card.addView(stdTv)
        row.addView(card)
        return TelemetryCard(card, valTv, peakTv)
    }

    private fun resetPeakHold() {
        maxRpm = 0; maxTpsDeg = 0.0; minTpsVolt = 9.99; maxTpsVolt = 0.0
        minAfr = 99.9; maxAfr = 0.0; minFt = 99.9; maxFt = -99.9
        maxO2Volt = 0.0; maxEct = -99; maxIat = -99; minMap = 999; maxMap = 0
        minBatt = 99.9; maxBatt = 0.0; maxIgn = -99.9; maxInj = 0.0

        listOf(
            cardRpm, cardTpsDeg, cardTpsVolt, cardAfr, cardFuelTrim, cardO2Volt,
            cardEct, cardIat, cardMap, cardBatt, cardIgn, cardInj
        ).forEach { it.tvPeak.text = "MAX -" }
        tvCsvFooter.text = "Peak Hold di-reset"
    }

    private fun toggleCsvRecording() {
        if (!isRecording) {
            csvBuffer.clear()
            csvBuffer.append("Timestamp,RPM,TPS_Deg,TPS_Volt,AFR,FuelTrim_Pct,O2_Volt,ECT_C,IAT_C,MAP_kPa,Batt_V,Ign_Deg,Inj_ms\n")
            isRecording = true
            btnRecCsv.text = "■ STOP"
            btnRecCsv.background = createPillDrawable("#DC2626", "#FCA5A5")
            btnRecCsv.setTextColor(Color.WHITE)
            tvCsvFooter.text = "CSV: Merekam..."
        } else {
            isRecording = false
            btnRecCsv.text = "● REC CSV"
            btnRecCsv.background = createPillDrawable("#1F1115", "#F87171")
            btnRecCsv.setTextColor(Color.parseColor("#FCA5A5"))
            saveCsvToDownloads()
        }
    }

    private fun saveCsvToDownloads() {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val fileName = "OngkiTuner_Log_$stamp.csv"
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        OutputStreamWriter(out).use { it.write(csvBuffer.toString()) }
                    }
                    tvCsvFooter.text = "CSV: $fileName"
                }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val file = File(dir, fileName)
                FileOutputStream(file).use { out ->
                    OutputStreamWriter(out).use { it.write(csvBuffer.toString()) }
                }
                tvCsvFooter.text = "CSV: $fileName"
            }
        } catch (e: Exception) {
            tvCsvFooter.text = "CSV Error: ${e.message}"
        }
    }

    private fun runDiagnosticScan() {
        val wasPolling = isPolling
        isPolling = false
        tvDtcCurrent.text = "Memindai memori ECU..."
        handler.postDelayed({
            try {
                val res = klineManager?.readFullDiagnostics()
                if (res != null) {
                    tvModeStatus.text = res.modeInfo
                    tvDtcCurrent.text = if (res.currentDtc.isEmpty()) {
                        "CURRENT DTC (KERUSAKAN AKTIF):\nTidak ada kerusakan aktif (Normal)."
                    } else {
                        "CURRENT DTC DITEMUKAN:\n" + res.currentDtc.joinToString("\n") { "• $it" }
                    }
                    tvDtcCurrent.setTextColor(
                        if (res.currentDtc.isEmpty()) Color.parseColor("#34D399") else Color.parseColor("#FF5252")
                    )

                    tvDtcHistory.text = if (res.historyDtc.isEmpty()) {
                        "HISTORY DTC (MEMORI TERSIMPAN):\nTidak ada riwayat kerusakan."
                    } else {
                        "HISTORY DTC TERSIMPAN:\n" + res.historyDtc.joinToString("\n") { "• $it" }
                    }
                    tvLog.text = res.rawDiagHex
                }
            } catch (e: Exception) {
                tvLog.text = "Diag Error: ${e.message}"
            }
            if (wasPolling) startLivePolling()
        }, 150)
    }

    private fun switchTab(index: Int) {
        styleActiveTab(index)
        viewLive.visibility = if (index == 0) View.VISIBLE else View.GONE
        viewDiag.visibility = if (index == 1) View.VISIBLE else View.GONE
        if (index == 1 && klineManager != null) {
            runDiagnosticScan()
        }
    }

    private fun createGridRow(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { bottomMargin = 8 }
        }
    }

    private fun requestFtdiConnection() {
        try {
            val ftdiDevice = usbManager.deviceList.values.firstOrNull { it.vendorId == 1027 }
            if (ftdiDevice == null) {
                updateConnectionBadge("FTDI MERAH TIDAK TERDETEKSI", "#FF5252")
                return
            }
            if (usbManager.hasPermission(ftdiDevice)) {
                connectToFtdi(ftdiDevice)
            } else {
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val permissionIntent = PendingIntent.getBroadcast(this, 0, Intent(ACTION_USB_PERMISSION), flags)
                usbManager.requestPermission(ftdiDevice, permissionIntent)
            }
        } catch (e: Exception) {
            tvLog.text = "USB Error: ${e.message}"
        }
    }

    private fun connectToFtdi(device: UsbDevice) {
        try {
            klineManager = HondaKlineManager(usbManager)
            val ok = klineManager?.connect(device) ?: false
            if (ok) {
                updateConnectionBadge("ONLINE • TERHUBUNG KE ECU HONDA", "#34D399")
                startLivePolling()
            } else {
                updateConnectionBadge("GAGAL WAKEUP • TUNGGU 2 DETIK", "#FF5252")
            }
        } catch (e: Exception) {
            tvLog.text = "Connect Error: ${e.message}"
        }
    }

    private fun applyCardAlert(card: TelemetryCard, isAlert: Boolean, normalValColor: Int = Color.parseColor("#F5D061")) {
        if (isAlert) {
            card.tvValue.setTextColor(Color.parseColor("#FF5252"))
            card.container.background = createLuxuryBox("#2B0E14", "#1A080C", "#FF1744", 3)
        } else {
            card.tvValue.setTextColor(normalValColor)
            card.container.background = createLuxuryBox("#0E1524", "#080C14", "#283548", 2)
        }
    }

    private fun startLivePolling() {
        isPolling = true
        handler.post(object : Runnable {
            override fun run() {
                if (!isPolling) return
                try {
                    val d = klineManager?.readLiveSensors()
                    if (d != null) {
                        tvBikeBadge.text = "ECU ${d.bikeName}"
                        tvPartSub.text = "PART ID: ${d.ecuPartCode} • K-LINE 10.4K"

                        tachoGauge.updateTelemetry(d.rpm, d.tpsAngle)
                        afrWaveView.pushSample(d.afr, d.o2Volt)

                        if (d.rpm > maxRpm) maxRpm = d.rpm
                        if (d.tpsAngle > maxTpsDeg) maxTpsDeg = d.tpsAngle
                        if (d.tpsVolt > 0.05 && d.tpsVolt < minTpsVolt) minTpsVolt = d.tpsVolt
                        if (d.tpsVolt > maxTpsVolt) maxTpsVolt = d.tpsVolt
                        if (d.rpm > 0) {
                            if (d.afr < minAfr) minAfr = d.afr
                            if (d.afr > maxAfr) maxAfr = d.afr
                            if (d.fuelTrimPercent < minFt) minFt = d.fuelTrimPercent
                            if (d.fuelTrimPercent > maxFt) maxFt = d.fuelTrimPercent
                            if (d.mapKpa < minMap) minMap = d.mapKpa
                        }
                        if (d.o2Volt > maxO2Volt) maxO2Volt = d.o2Volt
                        if (d.ectTemp > maxEct) maxEct = d.ectTemp
                        if (d.iatTemp > maxIat) maxIat = d.iatTemp
                        if (d.mapKpa > maxMap) maxMap = d.mapKpa
                        if (d.batteryVolt > 1.0 && d.batteryVolt < minBatt) minBatt = d.batteryVolt
                        if (d.batteryVolt > maxBatt) maxBatt = d.batteryVolt
                        if (d.ignitionAdv > maxIgn) maxIgn = d.ignitionAdv
                        if (d.injPulseMs > maxInj) maxInj = d.injPulseMs

                        cardRpm.tvValue.text = "${d.rpm}"
                        cardRpm.tvPeak.text = "MAX\n$maxRpm"

                        cardTpsDeg.tvValue.text = String.format(Locale.US, "%.1f°", d.tpsAngle)
                        cardTpsDeg.tvPeak.text = String.format(Locale.US, "MAX\n%.1f°", maxTpsDeg)

                        cardTpsVolt.tvValue.text = String.format(Locale.US, "%.2f", d.tpsVolt)
                        cardTpsVolt.tvPeak.text = if (maxTpsVolt > 0) String.format(Locale.US, "MAX\n%.2fV", maxTpsVolt) else "MAX -"

                        cardAfr.tvValue.text = String.format(Locale.US, "%.1f", d.afr)
                        cardAfr.tvPeak.text = if (maxAfr > 0) String.format(Locale.US, "%.1f-%.1f", minAfr, maxAfr) else "MAX -"

                        cardFuelTrim.tvValue.text = String.format(Locale.US, "%+.1f", d.fuelTrimPercent)
                        cardFuelTrim.tvPeak.text = if (maxFt > -90) String.format(Locale.US, "%+.0f/%+.0f%%", minFt, maxFt) else "MAX -"

                        cardO2Volt.tvValue.text = String.format(Locale.US, "%.2f", d.o2Volt)
                        cardO2Volt.tvPeak.text = String.format(Locale.US, "MAX\n%.2fV", maxO2Volt)

                        cardEct.tvValue.text = "${d.ectTemp}"
                        cardEct.tvPeak.text = if (maxEct > -90) "MAX\n${maxEct}°C" else "MAX -"

                        cardIat.tvValue.text = "${d.iatTemp}"
                        cardIat.tvPeak.text = if (maxIat > -90) "MAX\n${maxIat}°C" else "MAX -"

                        cardMap.tvValue.text = "${d.mapKpa}"
                        cardMap.tvPeak.text = if (minMap < 900) "MAX\n$minMap-$maxMap" else "MAX $maxMap"

                        cardBatt.tvValue.text = String.format(Locale.US, "%.1f", d.batteryVolt)
                        cardBatt.tvPeak.text = if (maxBatt > 0) String.format(Locale.US, "%.1f-%.1f", minBatt, maxBatt) else "MAX -"

                        cardIgn.tvValue.text = String.format(Locale.US, "%.1f°", d.ignitionAdv)
                        cardIgn.tvPeak.text = if (maxIgn > -90) String.format(Locale.US, "MAX\n%.1f°", maxIgn) else "MAX -"

                        cardInj.tvValue.text = String.format(Locale.US, "%.1f", d.injPulseMs)
                        cardInj.tvPeak.text = String.format(Locale.US, "MAX\n%.1fms", maxInj)

                        tvLog.text = d.rawHex

                        val isIdle = d.rpm in 800..2200 && d.tpsAngle < 1.5
                        applyCardAlert(cardRpm, isIdle && (d.rpm < 1200 || d.rpm > 1700))
                        applyCardAlert(cardTpsDeg, d.tpsAngle < 0.0 || d.tpsAngle > 84.0, Color.WHITE)
                        applyCardAlert(cardTpsVolt, (d.tpsAngle == 0.0 && (d.tpsVolt < 0.38 || d.tpsVolt > 0.62)) || d.tpsVolt > 4.85, Color.WHITE)
                        applyCardAlert(cardAfr, d.afr < 12.0 || d.afr > 16.0, Color.parseColor("#34D399"))
                        applyCardAlert(cardFuelTrim, d.fuelTrimPercent < -15.0 || d.fuelTrimPercent > 15.0, Color.parseColor("#34D399"))
                        applyCardAlert(cardO2Volt, d.o2Volt > 1.05, Color.WHITE)
                        applyCardAlert(cardEct, d.ectTemp < -10 || d.ectTemp > 110, Color.WHITE)
                        applyCardAlert(cardIat, d.iatTemp < 0 || d.iatTemp > 75, Color.WHITE)
                        applyCardAlert(cardMap, (isIdle && (d.mapKpa < 22 || d.mapKpa > 55)) || d.mapKpa > 110, Color.WHITE)
                        applyCardAlert(cardBatt, d.batteryVolt in 1.0..11.8 || d.batteryVolt > 15.2, Color.WHITE)
                        applyCardAlert(cardIgn, false, Color.WHITE)
                        applyCardAlert(cardInj, false, Color.WHITE)

                        if (isRecording) {
                            val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date())
                            csvBuffer.append("$ts,${d.rpm},${d.tpsAngle},${String.format(Locale.US, "%.2f", d.tpsVolt)},${d.afr},${d.fuelTrimPercent},${d.o2Volt},${d.ectTemp},${d.iatTemp},${d.mapKpa},${d.batteryVolt},${d.ignitionAdv},${d.injPulseMs}\n")
                        }
                    }
                } catch (e: Exception) {
                    tvLog.text = "Read Error: ${e.message}"
                }
                handler.postDelayed(this, 120)
            }
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        isPolling = false
        try {
            unregisterReceiver(usbReceiver)
        } catch (_: Exception) {}
        klineManager?.disconnect()
    }

    class LuxuryTachoView(context: Context) : View(context) {
        private var currentRpm = 0
        private var currentTps = 0.0
        private val numFmt = NumberFormat.getIntegerInstance(Locale.US)

        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 22f
            strokeCap = Paint.Cap.BUTT
            color = Color.parseColor("#1E293B")
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 22f
            strokeCap = Paint.Cap.BUTT
        }
        private val goldRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.parseColor("#88D4AF37")
        }
        private val minorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2f
            color = Color.parseColor("#64748B")
        }
        private val majorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 3.5f
            color = Color.parseColor("#E2E8F0")
        }
        private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
            color = Color.parseColor("#F5D061")
        }
        private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 23f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val rpmTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 68f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val rpmLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 20f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val tpsSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 21f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val arcRect = RectF()

        fun updateTelemetry(rpm: Int, tpsDeg: Double) {
            currentRpm = rpm.coerceIn(0, 11000)
            currentTps = tpsDeg
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height * 0.54f
            val radius = (minOf(width, height) * 0.44f).coerceAtLeast(100f)

            arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

            canvas.drawCircle(cx, cy, radius + 22f, goldRingPaint)
            canvas.drawArc(arcRect, 145f, 250f, false, trackPaint)

            val ratio = currentRpm / 11000f
            val sweep = 250f * ratio
            arcPaint.shader = LinearGradient(
                cx - radius, cy, cx + radius, cy,
                intArrayOf(Color.parseColor("#00E5FF"), Color.parseColor("#D4AF37"), Color.parseColor("#FF1744")),
                floatArrayOf(0f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
            if (sweep > 0f) {
                canvas.drawArc(arcRect, 145f, sweep, false, arcPaint)
            }

            for (step in 0..55) {
                val angleDeg = 145.0 + (250.0 * (step / 55.0))
                val rad = Math.toRadians(angleDeg)
                val isMajor = step % 5 == 0
                val isRedline = step >= 45
                val outerR = radius - 14f
                val innerR = if (isMajor) radius - 30f else radius - 22f

                val p = if (isMajor) majorTickPaint else minorTickPaint
                p.color = when {
                    isRedline -> Color.parseColor("#FF5252")
                    isMajor -> Color.parseColor("#F8FAFC")
                    else -> Color.parseColor("#64748B")
                }

                canvas.drawLine(
                    cx + (innerR * cos(rad)).toFloat(),
                    cy + (innerR * sin(rad)).toFloat(),
                    cx + (outerR * cos(rad)).toFloat(),
                    cy + (outerR * sin(rad)).toFloat(),
                    p
                )

                if (isMajor) {
                    val num = step / 5
                    val tx = cx + ((radius - 50f) * cos(rad)).toFloat()
                    val ty = cy + ((radius - 50f) * sin(rad)).toFloat() + 8f
                    numPaint.color = if (num >= 9) Color.parseColor("#FF5252") else Color.parseColor("#CBD5E1")
                    canvas.drawText("$num", tx, ty, numPaint)
                }
            }

            val needleRad = Math.toRadians(145.0 + sweep)
            canvas.drawLine(
                cx + (radius * 0.48f * cos(needleRad)).toFloat(),
                cy + (radius * 0.48f * sin(needleRad)).toFloat(),
                cx + ((radius - 8f) * cos(needleRad)).toFloat(),
                cy + ((radius - 8f) * sin(needleRad)).toFloat(),
                needlePaint
            )

            val hubR = radius * 0.46f
            canvas.drawCircle(cx, cy, hubR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#080C14") })
            canvas.drawCircle(cx, cy, hubR, goldRingPaint)

            canvas.drawText("x1000 RPM", cx, cy - hubR - 14f, rpmLabelPaint)
            canvas.drawText(numFmt.format(currentRpm), cx, cy + 16f, rpmTextPaint)
            canvas.drawText("RPM", cx, cy + 46f, rpmLabelPaint)

            val tpsPct = ((currentTps / 81.0) * 100.0).coerceIn(0.0, 100.0)
            canvas.drawText(
                String.format(Locale.US, "THROTTLE: %.1f° (%.0f%%)", currentTps, tpsPct),
                cx,
                cy + hubR + 34f,
                tpsSubPaint
            )
        }
    }

    class LiveWaveformView(context: Context) : View(context) {
        private val maxPoints = 64
        private val afrPoints = ArrayDeque<Float>()
        private val o2Points = ArrayDeque<Float>()

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#070B12") }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.parseColor("#283548")
        }
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#162032")
            strokeWidth = 1.5f
        }
        private val afrLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = Color.parseColor("#34D399")
        }
        private val o2LinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.parseColor("#F5D061")
        }
        private val pathAfr = Path()
        private val pathO2 = Path()

        fun pushSample(afr: Double, o2Volt: Double) {
            if (afrPoints.size >= maxPoints) afrPoints.removeFirst()
            if (o2Points.size >= maxPoints) o2Points.removeFirst()
            afrPoints.addLast(afr.toFloat().coerceIn(10f, 19f))
            o2Points.addLast(o2Volt.toFloat().coerceIn(0f, 1.25f))
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRoundRect(0f, 0f, w, h, 14f, 14f, bgPaint)

            for (i in 1..3) {
                val gy = (h / 4f) * i
                canvas.drawLine(0f, gy, w, gy, gridPaint)
            }
            for (j in 1..7) {
                val gx = (w / 8f) * j
                canvas.drawLine(gx, 0f, gx, h, gridPaint)
            }
            canvas.drawRoundRect(1f, 1f, w - 1f, h - 1f, 14f, 14f, borderPaint)

            if (afrPoints.size < 2) return
            pathAfr.reset()
            pathO2.reset()

            val stepX = w / (maxPoints - 1)
            afrPoints.forEachIndexed { idx, v ->
                val x = idx * stepX
                val normY = 1f - ((v - 10f) / 9f)
                val y = (normY * (h - 14f)) + 7f
                if (idx == 0) pathAfr.moveTo(x, y) else pathAfr.lineTo(x, y)
            }
            o2Points.forEachIndexed { idx, v ->
                val x = idx * stepX
                val normY = 1f - (v / 1.25f)
                val y = (normY * (h - 14f)) + 7f
                if (idx == 0) pathO2.moveTo(x, y) else pathO2.lineTo(x, y)
            }
            canvas.drawPath(pathAfr, afrLinePaint)
            canvas.drawPath(pathO2, o2LinePaint)
        }
    }
}
