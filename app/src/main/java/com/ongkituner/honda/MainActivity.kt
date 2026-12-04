package com.ongkituner.honda

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private val ACTION_USB_PERMISSION = "com.ongkituner.honda.USB_PERMISSION"
    private lateinit var usbManager: UsbManager
    private var klineManager: HondaKlineManager? = null

    private lateinit var tvStatus: TextView
    private lateinit var tvEcuType: TextView

    // Live Data Cards
    private lateinit var tvRpm: TextView
    private lateinit var tvTpsDeg: TextView
    private lateinit var tvTpsVolt: TextView
    private lateinit var tvAfr: TextView
    private lateinit var tvFuelTrim: TextView
    private lateinit var tvO2Volt: TextView
    private lateinit var tvEct: TextView
    private lateinit var tvIat: TextView
    private lateinit var tvMap: TextView
    private lateinit var tvBatt: TextView
    private lateinit var tvIgn: TextView
    private lateinit var tvInj: TextView
    private lateinit var tvLog: TextView

    // Tab Views
    private lateinit var viewLive: LinearLayout
    private lateinit var viewDiag: LinearLayout
    private lateinit var tvDtcCurrent: TextView
    private lateinit var tvDtcHistory: TextView
    private lateinit var tvModeStatus: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var isPolling = false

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

        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            runOnUiThread {
                tvLog.text = "ERROR: ${throwable.message}"
            }
        }

        buildFullUi()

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

    private fun buildFullUi() {
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#0B0F17")) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 48)
        }

        val header = TextView(this).apply {
            text = "ONGKITUNER PRO • PGM-FI"
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#00E5FF"))
            gravity = Gravity.CENTER
        }
        root.addView(header)

        tvEcuType = TextView(this).apply {
            text = "ECU: Auto-Detect Honda K-Line"
            textSize = 12f
            setTextColor(Color.parseColor("#90A4AE"))
            gravity = Gravity.CENTER
        }
        root.addView(tvEcuType)

        tvStatus = TextView(this).apply {
            text = "STATUS: Siap (Colok OTG + FTDI Merah)"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFD740"))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 18)
        }
        root.addView(tvStatus)

        val btnConnect = Button(this).apply {
            text = "CONNECT ECU (FTDI 10400 BPS)"
            setBackgroundColor(Color.parseColor("#00C853"))
            setTextColor(Color.WHITE)
            setOnClickListener { requestFtdiConnection() }
        }
        root.addView(btnConnect)

        // Navigasi 2 Tab Utama: LIVE DATA & DIAGNOSTIC
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 18, 0, 18)
        }
        val btnTab1 = createTabButton("LIVE DATA SENSOR") { switchTab(0) }
        val btnTab2 = createTabButton("DIAGNOSTIC & DTC") { switchTab(1) }
        tabBar.addView(btnTab1)
        tabBar.addView(btnTab2)
        root.addView(tabBar)

        // === TAB 1: LIVE DATA SENSOR + BATAS STANDAR HONDA ===
        viewLive = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val row1 = createGridRow()
        tvRpm = addGridCard(row1, "ENGINE RPM", "0 RPM", "Std: 1300–1500 RPM")
        tvTpsDeg = addGridCard(row1, "TPS ANGLE", "0.0°", "Std: 0.0° (WOT 76.5–81°)")
        viewLive.addView(row1)

        val row2 = createGridRow()
        tvTpsVolt = addGridCard(row2, "TPS VOLTAGE", "0.00 V", "Std: 0.41–0.57 V")
        tvAfr = addGridCard(row2, "AFR ESTIMATE", "14.7", "Std: 14.2–14.8")
        viewLive.addView(row2)

        val row3 = createGridRow()
        tvFuelTrim = addGridCard(row3, "FUEL TRIM (FT)", "0.0 %", "Std: -10% s/d +10%")
        tvO2Volt = addGridCard(row3, "O2 SENSOR VOLT", "0.00 V", "Std: 0.10–0.90 V")
        viewLive.addView(row3)

        val row4 = createGridRow()
        tvEct = addGridCard(row4, "SUHU MESIN (ECT)", "0 °C", "Std Kerja: 75–105 °C")
        tvIat = addGridCard(row4, "SUHU UDARA (IAT)", "0 °C", "Std: 25–55 °C")
        viewLive.addView(row4)

        val row5 = createGridRow()
        tvMap = addGridCard(row5, "MANIFOLD (MAP)", "0 kPa", "Idle: 28–42 | ON: ~98 kPa")
        tvBatt = addGridCard(row5, "TEGANGAN AKI", "0.0 V", "Std: 12.2–14.8 V")
        viewLive.addView(row5)

        val row6 = createGridRow()
        tvIgn = addGridCard(row6, "IGNITION TIMING", "0.0°", "Std Idle: 10°–15° BTDC")
        tvInj = addGridCard(row6, "INJECTOR PULSE", "0.0 ms", "Std Idle: 1.8–2.8 ms")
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
        ).apply { topMargin = 16 }

        tvModeStatus = TextView(this).apply {
            text = "STATUS ECU REAL-TIME:\n• Setting Altitude: Menunggu koneksi...\n• O2 Feedback: -\n• DLC / MIL Line: -"
            textSize = 13f
            setTextColor(Color.parseColor("#80DEEA"))
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(24, 20, 24, 20)
        }
        viewDiag.addView(tvModeStatus)

        val btnScanDtc = Button(this).apply {
            text = "SCAN DTC (CURRENT & HISTORY)"
            setBackgroundColor(Color.parseColor("#0288D1"))
            setTextColor(Color.WHITE)
            setOnClickListener { runDiagnosticScan() }
        }
        viewDiag.addView(btnScanDtc, lpDiag)

        tvDtcCurrent = TextView(this).apply {
            text = "CURRENT DTC (KERUSAKAN AKTIF):\nBelum dipindai."
            textSize = 13f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(24, 20, 24, 20)
        }
        viewDiag.addView(tvDtcCurrent, lpDiag)

        tvDtcHistory = TextView(this).apply {
            text = "HISTORY DTC (MEMORI TERSIMPAN):\nBelum dipindai."
            textSize = 13f
            setTextColor(Color.parseColor("#CFD8DC"))
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(24, 20, 24, 20)
        }
        viewDiag.addView(tvDtcHistory, lpDiag)

        val btnClearDtc = Button(this).apply {
            text = "CLEAR DTC & RESET ECM"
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
            setTextColor(Color.parseColor("#78909C"))
            setPadding(0, 24, 0, 0)
        }
        root.addView(tvLog)

        scroll.addView(root)
        setContentView(scroll)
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
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.parseColor("#1F2937"))
            setTextColor(Color.parseColor("#00E5FF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 10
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
            ).apply { bottomMargin = 12 }
        }
    }

    private fun addGridCard(row: LinearLayout, label: String, initVal: String, stdRange: String): TextView {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(20, 14, 20, 14)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 10
            }
        }
        val lbl = TextView(this).apply {
            text = label
            textSize = 10f
            setTextColor(Color.parseColor("#8B949E"))
        }
        val valTv = TextView(this).apply {
            text = initVal
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 2, 0, 2)
        }
        val stdTv = TextView(this).apply {
            text = stdRange
            textSize = 10f
            setTextColor(Color.parseColor("#4DD0E1"))
        }
        card.addView(lbl)
        card.addView(valTv)
        card.addView(stdTv)
        row.addView(card)
        return valTv
    }

    private fun requestFtdiConnection() {
        try {
            val ftdiDevice = usbManager.deviceList.values.firstOrNull { it.vendorId == 1027 }
            if (ftdiDevice == null) {
                tvStatus.text = "STATUS: FTDI Merah (VID 1027) Tidak Terdeteksi"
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
                tvStatus.text = "STATUS: TERHUBUNG KE ECU HONDA"
                tvStatus.setTextColor(Color.parseColor("#00E676"))
                startLivePolling()
            } else {
                tvStatus.text = "STATUS: Gagal Wakeup K-Line (Tunggu 2 Detik Setelah Kontak ON)"
                tvStatus.setTextColor(Color.parseColor("#FF5252"))
            }
        } catch (e: Exception) {
            tvLog.text = "Connect Error: ${e.message}"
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
                        tvRpm.text = "${d.rpm} RPM"
                        tvTpsDeg.text = String.format("%.1f°", d.tpsAngle)
                        tvTpsVolt.text = String.format("%.2f V", d.tpsVolt)
                        tvAfr.text = String.format("%.1f", d.afr)
                        tvFuelTrim.text = String.format("%+.1f %%", d.fuelTrimPercent)
                        tvO2Volt.text = String.format("%.2f V", d.o2Volt)
                        tvEct.text = "${d.ectTemp} °C"
                        tvIat.text = "${d.iatTemp} °C"
                        tvMap.text = "${d.mapKpa} kPa"
                        tvBatt.text = String.format("%.1f V", d.batteryVolt)
                        tvIgn.text = String.format("%.1f°", d.ignitionAdv)
                        tvInj.text = String.format("%.1f ms", d.injPulseMs)
                        tvLog.text = d.rawHex

                        // Peringatan Merah Otomatis jika di luar Batas Standar Honda PGM-FI
                        val errColor = Color.parseColor("#FF5252")
                        val okColor = Color.WHITE
                        val goodGreen = Color.parseColor("#00E676")

                        val isIdle = d.rpm in 800..2200 && d.tpsAngle < 1.5
                        tvRpm.setTextColor(if (isIdle && (d.rpm < 1200 || d.rpm > 1700)) errColor else okColor)
                        tvTpsDeg.setTextColor(if (d.tpsAngle < 0.0 || d.tpsAngle > 84.0) errColor else okColor)
                        tvTpsVolt.setTextColor(
                            if ((d.tpsAngle == 0.0 && (d.tpsVolt < 0.38 || d.tpsVolt > 0.62)) || d.tpsVolt > 4.85) errColor else okColor
                        )
                        tvAfr.setTextColor(if (d.afr < 12.0 || d.afr > 16.0) errColor else goodGreen)
                        tvFuelTrim.setTextColor(if (d.fuelTrimPercent < -15.0 || d.fuelTrimPercent > 15.0) errColor else okColor)
                        tvO2Volt.setTextColor(if (d.o2Volt > 1.05) errColor else okColor)
                        tvEct.setTextColor(if (d.ectTemp < -10 || d.ectTemp > 110) errColor else okColor)
                        tvIat.setTextColor(if (d.iatTemp < 0 || d.iatTemp > 75) errColor else okColor)
                        tvMap.setTextColor(
                            if ((isIdle && (d.mapKpa < 22 || d.mapKpa > 55)) || d.mapKpa > 110) errColor else okColor
                        )
                        tvBatt.setTextColor(
                            if (d.batteryVolt in 1.0..11.8 || d.batteryVolt > 15.2) errColor else okColor
                        )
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
