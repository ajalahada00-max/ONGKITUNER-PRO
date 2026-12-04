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
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private val ACTION_USB_PERMISSION = "com.ongkituner.honda.USB_PERMISSION"
    private lateinit var usbManager: UsbManager
    private var klineManager: HondaKlineManager? = null

    private lateinit var tvStatus: TextView
    private lateinit var tvEcuType: TextView

    // Kokpit Racing Cards
    private lateinit var tvRpm: TextView
    private lateinit var tvTpsDeg: TextView
    private lateinit var tvTpsVolt: TextView
    private lateinit var tvAfr: TextView
    private lateinit var tvFuelTrim: TextView
    private lateinit var tvEct: TextView
    private lateinit var tvIat: TextView
    private lateinit var tvMap: TextView
    private lateinit var tvBatt: TextView
    private lateinit var tvIgn: TextView
    private lateinit var tvInj: TextView
    private lateinit var tvLog: TextView

    // Tab Views
    private lateinit var viewCockpit: LinearLayout
    private lateinit var viewDiag: LinearLayout
    private lateinit var viewRemap: LinearLayout
    private lateinit var tvDtcResult: TextView
    private lateinit var tvModeStatus: TextView
    private lateinit var tvRemapStatus: TextView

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

        // Tombol Connect Utama
        val btnConnect = Button(this).apply {
            text = "CONNECT ECU (FTDI 10400 BPS)"
            setBackgroundColor(Color.parseColor("#00C853"))
            setTextColor(Color.WHITE)
            setOnClickListener { requestFtdiConnection() }
        }
        root.addView(btnConnect)

        // Bar Navigasi 3 Tab
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 18, 0, 18)
        }
        val btnTab1 = createTabButton("KOKPIT RACING") { switchTab(0) }
        val btnTab2 = createTabButton("DIAGNOSTIK") { switchTab(1) }
        val btnTab3 = createTabButton("REMAP KZR") { switchTab(2) }
        tabBar.addView(btnTab1)
        tabBar.addView(btnTab2)
        tabBar.addView(btnTab3)
        root.addView(tabBar)

        // === TAB 1: KOKPIT RACING (GRID 2 KOLOM) ===
        viewCockpit = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val row1 = createGridRow()
        tvRpm = addGridCard(row1, "ENGINE RPM", "0 RPM")
        tvTpsDeg = addGridCard(row1, "TPS ANGLE", "0.0°")
        viewCockpit.addView(row1)

        val row2 = createGridRow()
        tvTpsVolt = addGridCard(row2, "TPS VOLTAGE", "0.00 V")
        tvAfr = addGridCard(row2, "AFR / O2 LIVE", "14.7")
        viewCockpit.addView(row2)

        val row3 = createGridRow()
        tvFuelTrim = addGridCard(row3, "FUEL TRIM (FT)", "0.0 %")
        tvEct = addGridCard(row3, "SUHU MESIN (ECT)", "0 °C")
        viewCockpit.addView(row3)

        val row4 = createGridRow()
        tvIat = addGridCard(row4, "SUHU UDARA (IAT)", "0 °C")
        tvMap = addGridCard(row4, "MANIFOLD (MAP)", "0 kPa")
        viewCockpit.addView(row4)

        val row5 = createGridRow()
        tvBatt = addGridCard(row5, "TEGANGAN AKI", "0.0 V")
        tvIgn = addGridCard(row5, "IGNITION TIMING", "0.0°")
        viewCockpit.addView(row5)

        val row6 = createGridRow()
        tvInj = addGridCard(row6, "INJECTOR PULSE", "0.0 ms")
        addGridCard(row6, "PROTOKOL", "KWP 10.4k")
        viewCockpit.addView(row6)

        root.addView(viewCockpit)

        // === TAB 2: DIAGNOSTIK & MODE HONDA ===
        viewDiag = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        tvModeStatus = TextView(this).apply {
            text = "HONDA PGM-FI MODE 1–4 STATUS:\n• Mode 1 (Standard Map): AKTIF\n• Mode 2–4 (Altitude/Lean): SIAGA\n• Closed-Loop O2: TERPANTAU"
            textSize = 13f
            setTextColor(Color.parseColor("#80DEEA"))
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(24, 20, 24, 20)
        }
        viewDiag.addView(tvModeStatus)

        val btnScanDtc = Button(this).apply {
            text = "READ DTC (CEK KODE MIL)"
            setBackgroundColor(Color.parseColor("#0288D1"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                val dtcs = klineManager?.readDtcList() ?: emptyList()
                tvDtcResult.text = if (dtcs.isEmpty()) {
                    "HASIL SCAN DTC:\nTidak ada kode kerusakan tersimpan (Sistem Normal)."
                } else {
                    "KODE KERUSAKAN DITEMUKAN:\n" + dtcs.joinToString("\n") { "• ${it.code}: ${it.description}" }
                }
            }
        }
        val lpDiag = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 16 }
        viewDiag.addView(btnScanDtc, lpDiag)

        val btnClearDtc = Button(this).apply {
            text = "CLEAR DTC & RESET ECM"
            setBackgroundColor(Color.parseColor("#D50000"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                val ok = klineManager?.clearDtc() ?: false
                tvDtcResult.text = if (ok) {
                    "RESET ECM BERHASIL: Memori DTC dihapus & kalibrasi TPS/IACV di-reset."
                } else {
                    "Gagal mengirim Reset ECM. Pastikan kontak ON & ECU terhubung."
                }
            }
        }
        viewDiag.addView(btnClearDtc, lpDiag)

        tvDtcResult = TextView(this).apply {
            text = "Tekan READ DTC untuk memindai histori kerusakan sensor."
            textSize = 13f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(24, 24, 24, 24)
        }
        viewDiag.addView(tvDtcResult, lpDiag)

        root.addView(viewDiag)

        // === TAB 3: REMAP & TUNING KZR ===
        viewRemap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        var fuelTrimSet = 0
        var ignAdvSet = 0
        var rpmLimitSet = 10200

        val tvFuelLabel = TextView(this).apply {
            text = "FUEL TRIM GLOBAL (OS 100 / TB 34): 0 %"
            setTextColor(Color.WHITE)
            textSize = 14f
        }
        val seekFuel = SeekBar(this).apply {
            max = 40
            progress = 20
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    fuelTrimSet = p - 20
                    tvFuelLabel.text = "FUEL TRIM GLOBAL (OS 100 / TB 34): ${if (fuelTrimSet >= 0) "+$fuelTrimSet" else "$fuelTrimSet"} %"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }

        val tvIgnLabel = TextView(this).apply {
            text = "IGNITION TIMING OFFSET: 0°"
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(0, 16, 0, 0)
        }
        val seekIgn = SeekBar(this).apply {
            max = 16
            progress = 8
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    ignAdvSet = p - 8
                    tvIgnLabel.text = "IGNITION TIMING OFFSET: ${if (ignAdvSet >= 0) "+$ignAdvSet" else "$ignAdvSet"}°"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }

        val tvLimLabel = TextView(this).apply {
            text = "REV LIMITER TARGET: 10200 RPM"
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(0, 16, 0, 0)
        }
        val seekLim = SeekBar(this).apply {
            max = 30
            progress = 12
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    rpmLimitSet = 9000 + (p * 100)
                    tvLimLabel.text = "REV LIMITER TARGET: $rpmLimitSet RPM"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }

        val btnApplyMap = Button(this).apply {
            text = "KIRIM PARAMETER TUNING KE ECU"
            setBackgroundColor(Color.parseColor("#FF6D00"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                val pkt = klineManager?.applyKzrTrimAdjustment(fuelTrimSet, ignAdvSet, rpmLimitSet) ?: "OFFLINE"
                tvRemapStatus.text = "Paket Tuning KZR Terkirim:\nFuel ${if (fuelTrimSet >= 0) "+$fuelTrimSet" else "$fuelTrimSet"}% | Ign ${if (ignAdvSet >= 0) "+$ignAdvSet" else "$ignAdvSet"}° | Limiter $rpmLimitSet RPM\nHEX: $pkt"
            }
        }

        tvRemapStatus = TextView(this).apply {
            text = "Target ECU: 30400-KZRA-651 (Vario 125 KZR)\nPastikan tegangan aki > 12.2V sebelum mengirim data."
            textSize = 12f
            setTextColor(Color.parseColor("#FFD740"))
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(20, 20, 20, 20)
        }

        viewRemap.addView(tvFuelLabel)
        viewRemap.addView(seekFuel)
        viewRemap.addView(tvIgnLabel)
        viewRemap.addView(seekIgn)
        viewRemap.addView(tvLimLabel)
        viewRemap.addView(seekLim)
        viewRemap.addView(btnApplyMap, lpDiag)
        viewRemap.addView(tvRemapStatus, lpDiag)

        root.addView(viewRemap)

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

    private fun createTabButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            setBackgroundColor(Color.parseColor("#1F2937"))
            setTextColor(Color.parseColor("#00E5FF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 8
            }
            setOnClickListener { onClick() }
        }
    }

    private fun switchTab(index: Int) {
        viewCockpit.visibility = if (index == 0) View.VISIBLE else View.GONE
        viewDiag.visibility = if (index == 1) View.VISIBLE else View.GONE
        viewRemap.visibility = if (index == 2) View.VISIBLE else View.GONE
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

    private fun addGridCard(row: LinearLayout, label: String, initVal: String): TextView {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(20, 16, 20, 16)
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
        }
        card.addView(lbl)
        card.addView(valTv)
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
                        tvEct.text = "${d.ectTemp} °C"
                        tvIat.text = "${d.iatTemp} °C"
                        tvMap.text = "${d.mapKpa} kPa"
                        tvBatt.text = String.format("%.1f V", d.batteryVolt)
                        tvIgn.text = String.format("%.1f°", d.ignitionAdv)
                        tvInj.text = String.format("%.1f ms", d.injPulseMs)
                        tvLog.text = d.rawHex

                        // Peringatan visual merah jika sensor keluar batas aman
                        val errColor = Color.parseColor("#FF5252")
                        val okColor = Color.WHITE
                        tvEct.setTextColor(if (d.ectTemp > 110) errColor else okColor)
                        tvBatt.setTextColor(if (d.batteryVolt in 1.0..11.5 || d.batteryVolt > 15.2) errColor else okColor)
                        tvTpsVolt.setTextColor(if (d.tpsVolt < 0.35 || d.tpsVolt > 4.85) errColor else okColor)
                        tvAfr.setTextColor(if (d.afr < 11.5 || d.afr > 16.5) errColor else Color.parseColor("#00E676"))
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
