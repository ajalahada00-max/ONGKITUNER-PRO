package com.ongkituner.honda

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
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
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private val ACTION_USB_PERMISSION = "com.ongkituner.honda.USB_PERMISSION"
    private lateinit var usbManager: UsbManager
    private var klineManager: HondaKlineManager? = null

    private lateinit var tvStatus: TextView
    private lateinit var tvEcuType: TextView

    // Tachometer & TPS Bar
    private lateinit var barRpm: ProgressBar
    private lateinit var barTps: ProgressBar
    private lateinit var tvBarRpmLabel: TextView
    private lateinit var tvBarTpsLabel: TextView

    // Telemetry Cards (Value, Peak Text, Card Container)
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

    // Peak Hold State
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

    // CSV Logger State
    private var isRecording = false
    private val csvBuffer = StringBuilder()
    private lateinit var btnRecCsv: Button

    // Tab Views
    private lateinit var viewLive: LinearLayout
    private lateinit var viewDiag: LinearLayout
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
                        tvStatus.text = "STATUS: Izin USB Ditolak"
                        tvStatus.setTextColor(Color.parseColor("#FF5252"))
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            runOnUiThread {
                tvLog.text = "ERROR: ${throwable.message}"
            }
        }

        buildRacingUi()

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

    private fun buildRacingUi() {
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#070A10")) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 32, 24, 48)
        }

        // Header Racing Cluster
        val headerBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createCardDrawable("#0F1622", "#00E5FF", 2)
            setPadding(20, 16, 20, 16)
        }

        val header = TextView(this).apply {
            text = "ONGKITUNER PRO // TELEMETRY"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#00E5FF"))
            gravity = Gravity.CENTER
        }
        headerBox.addView(header)

        tvEcuType = TextView(this).apply {
            text = "ECU: Auto-Detect Honda PGM-FI K-Line"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
        }
        headerBox.addView(tvEcuType)

        tvStatus = TextView(this).apply {
            text = "STANDBY • Colok OTG + FTDI Merah"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFD740"))
            gravity = Gravity.CENTER
            setPadding(0, 6, 0, 10)
        }
        headerBox.addView(tvStatus)

        // Tachometer & TPS Bar
        tvBarRpmLabel = TextView(this).apply {
            text = "TACHO: 0 / 11000 RPM"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#38BDF8"))
        }
        headerBox.addView(tvBarRpmLabel)

        barRpm = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 11000
            progress = 0
            progressDrawable.setColorFilter(Color.parseColor("#00E676"), android.graphics.PorterDuff.Mode.SRC_IN)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 22
            ).apply { bottomMargin = 8 }
        }
        headerBox.addView(barRpm)

        tvBarTpsLabel = TextView(this).apply {
            text = "THROTTLE: 0.0° (0%)"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FBBF24"))
        }
        headerBox.addView(tvBarTpsLabel)

        barTps = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 820
            progress = 0
            progressDrawable.setColorFilter(Color.parseColor("#FF9100"), android.graphics.PorterDuff.Mode.SRC_IN)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 18
            )
        }
        headerBox.addView(barTps)
        root.addView(headerBox)

        // Action Bar: CONNECT | RESET PEAK | REC CSV
        val actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 14, 0, 10)
        }

        val btnConnect = Button(this).apply {
            text = "CONNECT"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.parseColor("#00C853"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f).apply { marginEnd = 8 }
            setOnClickListener { requestFtdiConnection() }
        }

        val btnResetPeak = Button(this).apply {
            text = "RESET PEAK"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.parseColor("#1E293B"))
            setTextColor(Color.parseColor("#38BDF8"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 8 }
            setOnClickListener { resetPeakHold() }
        }

        btnRecCsv = Button(this).apply {
            text = "REC CSV"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.parseColor("#1E293B"))
            setTextColor(Color.parseColor("#FF5252"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { toggleCsvRecording() }
        }

        actionBar.addView(btnConnect)
        actionBar.addView(btnResetPeak)
        actionBar.addView(btnRecCsv)
        root.addView(actionBar)

        // Tab Bar
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 6, 0, 14)
        }
        val btnTab1 = createTabButton("LIVE TELEMETRY") { switchTab(0) }
        val btnTab2 = createTabButton("DIAGNOSTIC & DTC") { switchTab(1) }
        tabBar.addView(btnTab1)
        tabBar.addView(btnTab2)
        root.addView(tabBar)

        // === TAB 1: LIVE TELEMETRY GRID ===
        viewLive = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val row1 = createGridRow()
        cardRpm = addTelemetryCard(row1, "ENGINE RPM", "0 RPM", "Std: 1300–1500 RPM")
        cardTpsDeg = addTelemetryCard(row1, "TPS ANGLE", "0.0°", "Std: 0.0° (WOT 76.5–81°)")
        viewLive.addView(row1)

        val row2 = createGridRow()
        cardTpsVolt = addTelemetryCard(row2, "TPS VOLTAGE", "0.00 V", "Std: 0.41–0.57 V")
        cardAfr = addTelemetryCard(row2, "AFR ESTIMATE", "14.7", "Std: 14.2–14.8")
        viewLive.addView(row2)

        val row3 = createGridRow()
        cardFuelTrim = addTelemetryCard(row3, "FUEL TRIM (FT)", "0.0 %", "Std: -10% s/d +10%")
        cardO2Volt = addTelemetryCard(row3, "O2 SENSOR VOLT", "0.00 V", "Std: 0.10–0.90 V")
        viewLive.addView(row3)

        val row4 = createGridRow()
        cardEct = addTelemetryCard(row4, "SUHU MESIN (ECT)", "0 °C", "Std Kerja: 75–105 °C")
        cardIat = addTelemetryCard(row4, "SUHU UDARA (IAT)", "0 °C", "Std: 25–55 °C")
        viewLive.addView(row4)

        val row5 = createGridRow()
        cardMap = addTelemetryCard(row5, "MANIFOLD (MAP)", "0 kPa", "Idle: 28–42 | ON: ~98 kPa")
        cardBatt = addTelemetryCard(row5, "TEGANGAN AKI", "0.0 V", "Std: 12.2–14.8 V")
        viewLive.addView(row5)

        val row6 = createGridRow()
        cardIgn = addTelemetryCard(row6, "IGNITION TIMING", "0.0°", "Std Idle: 10°–15° BTDC")
        cardInj = addTelemetryCard(row6, "INJECTOR PULSE", "0.0 ms", "Std Idle: 1.8–2.8 ms")
        viewLive.addView(row6)

        root.addView(viewLive)

        // === TAB 2: DIAGNOSTIC & DTC ===
        viewDiag = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        val lpDiag = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 14 }

        tvModeStatus = TextView(this).apply {
            text = "STATUS ECU REAL-TIME:\n• Setting Altitude: Menunggu koneksi...\n• O2 Feedback: -\n• DLC / MIL Line: -"
            textSize = 13f
            setTextColor(Color.parseColor("#80DEEA"))
            background = createCardDrawable("#0F1622", "#1E293B", 2)
            setPadding(22, 18, 22, 18)
        }
        viewDiag.addView(tvModeStatus)

        val btnScanDtc = Button(this).apply {
            text = "SCAN DTC (CURRENT & HISTORY)"
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.parseColor("#0288D1"))
            setTextColor(Color.WHITE)
            setOnClickListener { runDiagnosticScan() }
        }
        viewDiag.addView(btnScanDtc, lpDiag)

        tvDtcCurrent = TextView(this).apply {
            text = "CURRENT DTC (KERUSAKAN AKTIF):\nBelum dipindai."
            textSize = 13f
            setTextColor(Color.WHITE)
            background = createCardDrawable("#0F1622", "#1E293B", 2)
            setPadding(22, 18, 22, 18)
        }
        viewDiag.addView(tvDtcCurrent, lpDiag)

        tvDtcHistory = TextView(this).apply {
            text = "HISTORY DTC (MEMORI TERSIMPAN):\nBelum dipindai."
            textSize = 13f
            setTextColor(Color.parseColor("#CFD8DC"))
            background = createCardDrawable("#0F1622", "#1E293B", 2)
            setPadding(22, 18, 22, 18)
        }
        viewDiag.addView(tvDtcHistory, lpDiag)

        val btnClearDtc = Button(this).apply {
            text = "CLEAR DTC & RESET ECM"
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.parseColor("#D50000"))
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

        tvLog = TextView(this).apply {
            text = "Log: Menunggu koneksi DLC Honda..."
            textSize = 11f
            setTextColor(Color.parseColor("#64748B"))
            setPadding(4, 20, 4, 0)
        }
        root.addView(tvLog)

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun createCardDrawable(fillHex: String, strokeHex: String, strokeWidthPx: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 16f
            setColor(Color.parseColor(fillHex))
            setStroke(strokeWidthPx, Color.parseColor(strokeHex))
        }
    }

    private fun addTelemetryCard(row: LinearLayout, label: String, initVal: String, stdRange: String): TelemetryCard {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createCardDrawable("#0F1622", "#1E293B", 2)
            setPadding(18, 12, 18, 12)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 8
            }
        }

        val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val lbl = TextView(this).apply {
            text = label
            textSize = 9.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#94A3B8"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val peakTv = TextView(this).apply {
            text = "MAX -"
            textSize = 9f
            setTextColor(Color.parseColor("#F59E0B"))
            gravity = Gravity.END
        }
        topRow.addView(lbl)
        topRow.addView(peakTv)

        val valTv = TextView(this).apply {
            text = initVal
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 2, 0, 2)
        }
        val stdTv = TextView(this).apply {
            text = stdRange
            textSize = 9.5f
            setTextColor(Color.parseColor("#38BDF8"))
        }

        card.addView(topRow)
        card.addView(valTv)
        card.addView(stdTv)
        row.addView(card)
        return TelemetryCard(card, valTv, peakTv)
    }

    private fun resetPeakHold() {
        maxRpm = 0
        maxTpsDeg = 0.0
        minTpsVolt = 9.99
        maxTpsVolt = 0.0
        minAfr = 99.9
        maxAfr = 0.0
        minFt = 99.9
        maxFt = -99.9
        maxO2Volt = 0.0
        maxEct = -99
        maxIat = -99
        minMap = 999
        maxMap = 0
        minBatt = 99.9
        maxBatt = 0.0
        maxIgn = -99.9
        maxInj = 0.0

        listOf(
            cardRpm, cardTpsDeg, cardTpsVolt, cardAfr, cardFuelTrim, cardO2Volt,
            cardEct, cardIat, cardMap, cardBatt, cardIgn, cardInj
        ).forEach { it.tvPeak.text = "MAX -" }
        tvLog.text = "Peak Hold di-reset ke 0."
    }

    private fun toggleCsvRecording() {
        if (!isRecording) {
            csvBuffer.clear()
            csvBuffer.append("Timestamp,RPM,TPS_Deg,TPS_Volt,AFR,FuelTrim_Pct,O2_Volt,ECT_C,IAT_C,MAP_kPa,Batt_V,Ign_Deg,Inj_ms\n")
            isRecording = true
            btnRecCsv.text = "STOP & SAVE"
            btnRecCsv.setBackgroundColor(Color.parseColor("#D50000"))
            btnRecCsv.setTextColor(Color.WHITE)
            tvLog.text = "Merekam data telemetry ke CSV..."
        } else {
            isRecording = false
            btnRecCsv.text = "REC CSV"
            btnRecCsv.setBackgroundColor(Color.parseColor("#1E293B"))
            btnRecCsv.setTextColor(Color.parseColor("#FF5252"))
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
                    tvLog.text = "CSV Tersimpan: Download/$fileName"
                }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val file = File(dir, fileName)
                FileOutputStream(file).use { out ->
                    OutputStreamWriter(out).use { it.write(csvBuffer.toString()) }
                }
                tvLog.text = "CSV Tersimpan: ${file.absolutePath}"
            }
        } catch (e: Exception) {
            tvLog.text = "Gagal simpan CSV: ${e.message}"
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
                        if (res.currentDtc.isEmpty()) Color.parseColor("#00E676") else Color.parseColor("#FF5252")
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

    private fun createTabButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.parseColor("#131C2B"))
            setTextColor(Color.parseColor("#00E5FF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 8
            }
            setOnClickListener { onClick() }
        }
    }

    private fun switchTab(index: Int) {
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
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 10 }
        }
    }

    private fun requestFtdiConnection() {
        try {
            val ftdiDevice = usbManager.deviceList.values.firstOrNull { it.vendorId == 1027 }
            if (ftdiDevice == null) {
                tvStatus.text = "FTDI MERAH (VID 1027) TIDAK TERDETEKSI"
                tvStatus.setTextColor(Color.parseColor("#FF5252"))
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
                tvStatus.text = "ONLINE • TERHUBUNG KE ECU HONDA"
                tvStatus.setTextColor(Color.parseColor("#00E676"))
                startLivePolling()
            } else {
                tvStatus.text = "GAGAL WAKEUP • Tunggu 2 Detik Setelah Kontak ON"
                tvStatus.setTextColor(Color.parseColor("#FF5252"))
            }
        } catch (e: Exception) {
            tvLog.text = "Connect Error: ${e.message}"
        }
    }

    private fun applyCardAlert(card: TelemetryCard, isAlert: Boolean, normalValColor: Int = Color.WHITE) {
        if (isAlert) {
            card.tvValue.setTextColor(Color.parseColor("#FF5252"))
            card.container.background = createCardDrawable("#260D12", "#FF1744", 3)
        } else {
            card.tvValue.setTextColor(normalValColor)
            card.container.background = createCardDrawable("#0F1622", "#1E293B", 2)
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
                        tvEcuType.text = "ECU: ${d.ecuProfile}"

                        // Update Tachometer & TPS Bar
                        barRpm.progress = d.rpm.coerceIn(0, 11000)
                        val barColor = when {
                            d.rpm >= 9000 -> "#FF1744"
                            d.rpm >= 7000 -> "#FFAB00"
                            else -> "#00E676"
                        }
                        barRpm.progressDrawable.setColorFilter(Color.parseColor(barColor), android.graphics.PorterDuff.Mode.SRC_IN)
                        tvBarRpmLabel.text = "TACHO: ${d.rpm} / 11000 RPM"

                        val tpsPct = ((d.tpsAngle / 81.0) * 100.0).coerceIn(0.0, 100.0)
                        barTps.progress = (d.tpsAngle * 10).toInt().coerceIn(0, 820)
                        tvBarTpsLabel.text = String.format("THROTTLE: %.1f° (%.0f%%)", d.tpsAngle, tpsPct)

                        // Update Peak Hold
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

                        // Update Card Texts & Peaks
                        cardRpm.tvValue.text = "${d.rpm} RPM"
                        cardRpm.tvPeak.text = "MAX $maxRpm"

                        cardTpsDeg.tvValue.text = String.format("%.1f°", d.tpsAngle)
                        cardTpsDeg.tvPeak.text = String.format("MAX %.1f°", maxTpsDeg)

                        cardTpsVolt.tvValue.text = String.format("%.2f V", d.tpsVolt)
                        cardTpsVolt.tvPeak.text = if (maxTpsVolt > 0) String.format("%.2f–%.2fV", minTpsVolt, maxTpsVolt) else "MAX -"

                        cardAfr.tvValue.text = String.format("%.1f", d.afr)
                        cardAfr.tvPeak.text = if (maxAfr > 0) String.format("%.1f–%.1f", minAfr, maxAfr) else "MAX -"

                        cardFuelTrim.tvValue.text = String.format("%+.1f %%", d.fuelTrimPercent)
                        cardFuelTrim.tvPeak.text = if (maxFt > -90) String.format("%+.0f/%+.0f%%", minFt, maxFt) else "MAX -"

                        cardO2Volt.tvValue.text = String.format("%.2f V", d.o2Volt)
                        cardO2Volt.tvPeak.text = String.format("MAX %.2fV", maxO2Volt)

                        cardEct.tvValue.text = "${d.ectTemp} °C"
                        cardEct.tvPeak.text = if (maxEct > -90) "MAX $maxEct°" else "MAX -"

                        cardIat.tvValue.text = "${d.iatTemp} °C"
                        cardIat.tvPeak.text = if (maxIat > -90) "MAX $maxIat°" else "MAX -"

                        cardMap.tvValue.text = "${d.mapKpa} kPa"
                        cardMap.tvPeak.text = if (minMap < 900) "$minMap–$maxMap" else "MAX $maxMap"

                        cardBatt.tvValue.text = String.format("%.1f V", d.batteryVolt)
                        cardBatt.tvPeak.text = if (maxBatt > 0) String.format("%.1f–%.1fV", minBatt, maxBatt) else "MAX -"

                        cardIgn.tvValue.text = String.format("%.1f°", d.ignitionAdv)
                        cardIgn.tvPeak.text = if (maxIgn > -90) String.format("MAX %.1f°", maxIgn) else "MAX -"

                        cardInj.tvValue.text = String.format("%.1f ms", d.injPulseMs)
                        cardInj.tvPeak.text = String.format("MAX %.1fms", maxInj)

                        if (!isRecording) tvLog.text = d.rawHex

                        // Border & Text Alert Standar Honda PGM-FI
                        val isIdle = d.rpm in 800..2200 && d.tpsAngle < 1.5
                        applyCardAlert(cardRpm, isIdle && (d.rpm < 1200 || d.rpm > 1700))
                        applyCardAlert(cardTpsDeg, d.tpsAngle < 0.0 || d.tpsAngle > 84.0)
                        applyCardAlert(cardTpsVolt, (d.tpsAngle == 0.0 && (d.tpsVolt < 0.38 || d.tpsVolt > 0.62)) || d.tpsVolt > 4.85)
                        applyCardAlert(cardAfr, d.afr < 12.0 || d.afr > 16.0, Color.parseColor("#00E676"))
                        applyCardAlert(cardFuelTrim, d.fuelTrimPercent < -15.0 || d.fuelTrimPercent > 15.0)
                        applyCardAlert(cardO2Volt, d.o2Volt > 1.05)
                        applyCardAlert(cardEct, d.ectTemp < -10 || d.ectTemp > 110)
                        applyCardAlert(cardIat, d.iatTemp < 0 || d.iatTemp > 75)
                        applyCardAlert(cardMap, (isIdle && (d.mapKpa < 22 || d.mapKpa > 55)) || d.mapKpa > 110)
                        applyCardAlert(cardBatt, d.batteryVolt in 1.0..11.8 || d.batteryVolt > 15.2)

                        // Rekam CSV jika aktif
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
}
