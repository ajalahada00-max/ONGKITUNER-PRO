
package com.ongkituner.honda

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlin.math.roundToInt

data class HondaLiveData(
    val rpm: Int,
    val tpsVolt: Double,
    val tpsAngle: Double,
    val ectTemp: Int,
    val iatTemp: Int,
    val mapKpa: Int,
    val batteryVolt: Double
)

class HondaKlineManager(private val usbManager: UsbManager) {

    private var port: UsbSerialPort? = null

    fun connect(device: UsbDevice): Boolean {
        val driver = UsbSerialProber.getDefaultProber().probeDevice(device) ?: return false
        val connection = usbManager.openDevice(device) ?: return false
        val serialPort = driver.ports.firstOrNull() ?: return false

        serialPort.open(connection)
        serialPort.setParameters(10400, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        serialPort.dtr = true
        serialPort.rts = true
        port = serialPort

        // Honda K-Line Wakeup Pulse: Break Low 70ms -> High 130ms
        try {
            serialPort.setBreak(true)
            Thread.sleep(70)
            serialPort.setBreak(false)
            Thread.sleep(130)
        } catch (_: Exception) {
            Thread.sleep(200)
        }

        // Paket inisialisasi ECU Honda: FE 04 72 8C
        val initCmd = byteArrayOf(0xFE.toByte(), 0x04, 0x72, 0x8C.toByte())
        val resp = sendAndReceive(initCmd, 150)
        return resp.isNotEmpty()
    }

    fun readLiveTable11(): HondaLiveData? {
        // Request Tabel 0x11: 72 05 71 11 07
        val req = byteArrayOf(0x72, 0x05, 0x71, 0x11, 0x07)
        val raw = sendAndReceive(req, 100)

        // Cari header balasan ECU: 02 xx 71 11 ...
        val idx = findHeaderIndex(raw, 0x71, 0x11)
        if (idx == -1 || raw.size < idx + 14) return null

        val d = raw.copyOfRange(idx + 2, raw.size)
        if (d.size < 12) return null

        val rpm = ((d[0].toInt() and 0xFF) shl 8) or (d[1].toInt() and 0xFF)
        val tpsRaw = d[2].toInt() and 0xFF
        val ectRaw = d[4].toInt() and 0xFF
        val iatRaw = d[6].toInt() and 0xFF
        val mapKpa = d[8].toInt() and 0xFF
        val battRaw = d[10].toInt() and 0xFF

        val tpsVolt = (tpsRaw * 5.0) / 255.0
        val tpsAngle = ((tpsRaw / 255.0) * 81.0 * 10.0).roundToInt() / 10.0
        val ectTemp = ectRaw - 40
        val iatTemp = iatRaw - 40
        val batteryVolt = battRaw / 10.0

        return HondaLiveData(
            rpm = rpm,
            tpsVolt = tpsVolt,
            tpsAngle = tpsAngle,
            ectTemp = ectTemp,
            iatTemp = iatTemp,
            mapKpa = mapKpa,
            batteryVolt = batteryVolt
        )
    }

    fun clearDtc(): Boolean {
        // Perintah Clear DTC / Reset ECM Honda: 72 05 60 00 29
        val resetCmd = byteArrayOf(0x72, 0x05, 0x60, 0x00, 0x29)
        val resp = sendAndReceive(resetCmd, 150)
        return resp.isNotEmpty()
    }

    private fun sendAndReceive(cmd: ByteArray, waitMs: Long): ByteArray {
        val p = port ?: return ByteArray(0)
        return try {
            p.write(cmd, 100)
            Thread.sleep(waitMs)
            val buffer = ByteArray(64)
            val len = p.read(buffer, 100)
            if (len > 0) buffer.copyOf(len) else ByteArray(0)
        } catch (_: Exception) {
            ByteArray(0)
        }
    }

    private fun findHeaderIndex(buf: ByteArray, b1: Int, b2: Int): Int {
        for (i in 0 until buf.size - 1) {
            if ((buf[i].toInt() and 0xFF) == b1 && (buf[i + 1].toInt() and 0xFF) == b2) {
                return i
            }
        }
        return -1
    }

    fun disconnect() {
        try {
            port?.close()
        } catch (_: Exception) {
        } finally {
            port = null
        }
    }
}
