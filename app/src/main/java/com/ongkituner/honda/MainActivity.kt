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
    private lateinit var tvRpm: TextView
    private lateinit var tvTps: TextView
    private lateinit var tvEct: TextView
    private lateinit var tvIat: TextView
    private lateinit var tvMap: TextView
    private lateinit var tvBatt: TextView
    private lateinit var tvLog: TextView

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
                tvLog.text = "CRASH LOG:\n${throwable.stackTraceToString()}"
            }
        }

        buildDashboardUi()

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

    private fun buildDashboardUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1117"))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 48, 36, 48)
        }

        val title = TextView(this).apply {
            text = "ONGKITUNER PRO • KZR K-LINE"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#00E5FF"))
            gravity = Gravity.CENTER
        }
        root.addView(title)

        tvStatus = TextView(this).apply {
            text = "STATUS: Siap (Hubungkan OTG + FTDI Merah)"
            textSize = 14f
            setTextColor(Color.parseColor("#FFD740"))
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 28)
        }
        root.addView(tvStatus)

        tvRpm = createSensorCard(root, "ENGINE RPM", "0 RPM")
        tvTps = createSensorCard(root, "TPS ANGLE / VOLT", "0.0° (0.00 V)")
        tvEct = createSensorCard(root, "SUHU MESIN (ECT)", "0 °C")
        tvIat = createSensorCard(root, "SUHU UDARA (IAT)", "0 °C")
        tvMap = createSensorCard(root, "TEKANAN MANIFOLD (MAP)", "0 kPa")
        tvBatt = createSensorCard(root, "TEGANGAN AKI", "0.0 V")

        val btnConnect = Button(this).apply {
            text = "CONNECT ECU (FTDI 10400 BPS)"
            setBackgroundColor(Color.parseColor("#00C853"))
            setTextColor(Color.WHITE)
            setOnClickListener { requestFtdiConnection() }
        }
        root.addView(btnConnect)

        val btnReset = Button(this).apply {
            text = "CLEAR DTC / RESET ECM"
            setBackgroundColor(Color.parseColor("#D50000"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                try {
                    klineManager?.clearDtc()
                    tvLog.text = "Perintah Clear DTC / Reset ECM terkirim."
                } catch (e: Exception) {
                    tvLog.text = "Gagal Reset: ${e.message}"
                }
            }
        }
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 20 }
        root.addView(btnReset, params)

        tvLog = TextView(this).apply {
            text = "Log: Menunggu koneksi DLC Honda..."
            textSize = 12f
            setTextColor(Color.parseColor("#90A4AE"))
            setPadding(0, 28, 0, 0)
        }
        root.addView(tvLog)

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun createSensorCard(parent: LinearLayout, label: String, initialValue: String): TextView {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(28, 20, 28, 20)
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = 16 }

        val lbl = TextView(this).apply {
            text = label
            textSize = 11f
            setTextColor(Color.parseColor("#8B949E"))
        }
        val valTv = TextView(this).apply {
            text = initialValue
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        box.addView(lbl)
        box.addView(valTv)
        parent.addView(box, lp)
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
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE
                } else {
                    0
                }
                val permissionIntent = PendingIntent.getBroadcast(
                    this, 0, Intent(ACTION_USB_PERMISSION), flags
                )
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
                tvStatus.text = "STATUS: Gagal Wakeup K-Line (Cek Kontak ON)"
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
                    val data = klineManager?.readLiveTable11()
                    if (data != null) {
                        tvRpm.text = "${data.rpm} RPM"
                        tvTps.text = String.format("%.1f° (%.2f V)", data.tpsAngle, data.tpsVolt)
                        tvEct.text = "${data.ectTemp} °C"
                        tvIat.text = "${data.iatTemp} °C"
                        tvMap.text = "${data.mapKpa} kPa"
                        tvBatt.text = String.format("%.1f V", data.batteryVolt)
tvLog.text = data.rawHex

                        // Peringatan merah jika suhu mesin > 110°C atau aki drop < 11.5V
                        tvEct.setTextColor(if (data.ectTemp > 110) Color.parseColor("#FF5252") else Color.WHITE)
                        tvBatt.setTextColor(if (data.batteryVolt < 11.5) Color.parseColor("#FF5252") else Color.WHITE)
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

