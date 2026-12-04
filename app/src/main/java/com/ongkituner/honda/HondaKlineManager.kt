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
    val batteryVolt: Double,
    val rawHex: String
)

class HondaKlineManager(private val usbManager: UsbManager) {

    private var port: UsbSerialPort? = null
    private var activeTable: Byte = 0x11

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

        // Bersihkan buffer sisa
        val dummy = ByteArray(64)
        serialPort.read(dummy, 20)

        // Paket inisialisasi ECU Honda: FE 04 72 8C
        val initCmd = byteArrayOf(0xFE.toByte(), 0x04, 0x72, 0x8C.toByte())
        val resp = sendAndReceiveWithoutEcho(initCmd, 160)

        // Validasi balasan asli ECU (bukan sekadar echo 4 byte)
        val hasEcuReply = resp.any { (it.toInt() and 0xFF) == 0x0E || (it.toInt() and 0xFF) == 0x72 }
        if (!hasEcuReply) return false

        // Deteksi tabel aktif pada ECU Vario 125 KZR (coba 0x11, 0x10, 0x17)
        val candidates = listOf(0x11.toByte(), 0x10.toByte(), 0x17.toByte())
        for (tbl in candidates) {
            val testResp = queryTable(tbl)
            if (testResp.size >= 14) {
                activeTable = tbl
                break
            }
        }
        return true
    }

    private fun queryTable(tableId: Byte): ByteArray {
        val b0 = 0x72.toByte()
        val b1 = 0x05.toByte()
        val b2 = 0x71.toByte()
        val sum = (b0.toInt() and 0xFF) + (b1.toInt() and 0xFF) + (b2.toInt() and 0xFF) + (tableId.toInt() and 0xFF)
        val checksum = ((0x100 - (sum and 0xFF)) and 0xFF).toByte()
        val req = byteArrayOf(b0, b1, b2, tableId, checksum)
        return sendAndReceiveWithoutEcho(req, 110)
    }

    fun readLiveTable11(): HondaLiveData? {
        val raw = queryTable(activeTable)
        val hexStr = raw.joinToString(" ") { String.format("%02X", it) }

        // Cari header balasan asli dari ECU: 02 <len> 71 <tableId> ...
        val idx = findEcuResponseIndex(raw, 0x71, activeTable.toInt() and 0xFF)
        if (idx == -1 || raw.size < idx + 15) {
            return HondaLiveData(0, 0.0, 0.0, 0, 0, 0, 0.0, "RAW: $hexStr")
        }

        // Payload sensor dimulai 2 byte setelah 71 <tableId>
        val d = raw.copyOfRange(idx + 2, raw.size)
        if (d.size < 13) {
            return HondaLiveData(0, 0.0, 0.0, 0, 0, 0, 0.0, "SHORT: $hexStr")
        }

        val rpm = ((d[0].toInt() and 0xFF) shl 8) or (d[1].toInt() and 0xFF)
        val tpsVoltRaw = d[2].toInt() and 0xFF
        val tpsDegRaw = d[3].toInt() and 0xFF
        val ectVoltRaw = d[4].toInt() and 0xFF
        val ectTempRaw = d[5].toInt() and 0xFF
        val iatTempRaw = d[7].toInt() and 0xFF
        val mapKpa = d[9].toInt() and 0xFF
        val battRaw = d[11].toInt() and 0xFF

        val tpsVolt = (tpsVoltRaw * 5.0) / 255.0
        val tpsAngle = ((tpsDegRaw / 255.0) * 81.0 * 10.0).roundToInt() / 10.0
        val ectTemp = ectTempRaw - 40
        val iatTemp = iatTempRaw - 40
        val batteryVolt = battRaw / 10.0

        return HondaLiveData(
            rpm = rpm,
            tpsVolt = tpsVolt,
            tpsAngle = tpsAngle,
            ectTemp = ectTemp,
            iatTemp = iatTemp,
            mapKpa = mapKpa,
            batteryVolt = batteryVolt,
            rawHex = "TBL ${String.format("%02X", activeTable)}: $hexStr"
        )
    }

    fun clearDtc(): Boolean {
        val resetCmd = byteArrayOf(0x72, 0x05, 0x60, 0x00, 0x29)
        val resp = sendAndReceiveWithoutEcho(resetCmd, 160)
        return resp.isNotEmpty()
    }

    private fun sendAndReceiveWithoutEcho(cmd: ByteArray, waitMs: Long): ByteArray {
        val p = port ?: return ByteArray(0)
        return try {
            p.write(cmd, 100)
            Thread.sleep(waitMs)
            val buffer = ByteArray(128)
            val len = p.read(buffer, 100)
            if (len <= 0) return ByteArray(0)

            val all = buffer.copyOf(len)
            // Potong echo di awal jika cocok persis dengan paket perintah yang baru dikirim
            if (all.size >= cmd.size && all.copyOfRange(0, cmd.size).contentEquals(cmd)) {
                all.copyOfRange(cmd.size, all.size)
            } else {
                all
            }
        } catch (_: Exception) {
            ByteArray(0)
        }
    }

    private fun findEcuResponseIndex(buf: ByteArray, b1: Int, b2: Int): Int {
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
