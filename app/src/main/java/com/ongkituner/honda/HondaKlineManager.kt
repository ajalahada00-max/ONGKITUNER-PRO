package com.ongkituner.honda

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlin.math.roundToInt

data class HondaLiveData(
    val ecuProfile: String,
    val rpm: Int,
    val tpsVolt: Double,
    val tpsAngle: Double,
    val ectTemp: Int,
    val iatTemp: Int,
    val mapKpa: Int,
    val batteryVolt: Double,
    val afr: Double,
    val fuelTrimPercent: Double,
    val ignitionAdv: Double,
    val injPulseMs: Double,
    val rawHex: String
)

data class DtcItem(
    val code: String,
    val description: String
)

class HondaKlineManager(private val usbManager: UsbManager) {

    private var port: UsbSerialPort? = null
    private var activeTable: Byte = 0x17
    private var detectedProfile: String = "Honda KZR (Tbl 0x17)"

    fun connect(device: UsbDevice): Boolean {
        val driver = UsbSerialProber.getDefaultProber().probeDevice(device) ?: return false
        val connection = usbManager.openDevice(device) ?: return false
        val serialPort = driver.ports.firstOrNull() ?: return false

        serialPort.open(connection)
        serialPort.setParameters(10400, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        serialPort.dtr = true
        serialPort.rts = true
        port = serialPort

        try {
            serialPort.setBreak(true)
            Thread.sleep(70)
            serialPort.setBreak(false)
            Thread.sleep(130)
        } catch (_: Exception) {
            Thread.sleep(200)
        }

        val dummy = ByteArray(64)
        serialPort.read(dummy, 20)

        val initCmd = byteArrayOf(0xFE.toByte(), 0x04, 0x72, 0x8C.toByte())
        val resp = sendAndReceiveWithoutEcho(initCmd, 160)

        val hasEcuReply = resp.any { (it.toInt() and 0xFF) == 0x0E || (it.toInt() and 0xFF) == 0x72 }
        if (!hasEcuReply) return false

        // Auto-detect tabel aktif untuk multi-motor Honda K-Line
        val candidates = listOf(
            0x17.toByte() to "Vario 125 KZR / PGM-FI (0x17)",
            0x11.toByte() to "Honda eSP / Sport K-Line (0x11)",
            0x10.toByte() to "Honda PGM-FI Gen-1 (0x10)"
        )
        for ((tbl, label) in candidates) {
            val testResp = queryTable(tbl)
            val idx = findEcuResponseIndex(testResp, 0x71, tbl.toInt() and 0xFF)
            if (idx != -1 && testResp.size >= idx + 14) {
                activeTable = tbl
                detectedProfile = label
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
        return sendAndReceiveWithoutEcho(req, 105)
    }

    fun readLiveSensors(): HondaLiveData? {
        val raw = queryTable(activeTable)
        val hexStr = raw.joinToString(" ") { String.format("%02X", it) }
        val tblInt = activeTable.toInt() and 0xFF

        val idx = findEcuResponseIndex(raw, 0x71, tblInt)
        if (idx == -1 || raw.size < idx + 14) {
            return HondaLiveData(detectedProfile, 0, 0.0, 0.0, 0, 0, 0, 0.0, 14.7, 0.0, 0.0, 0.0, "WAIT: $hexStr")
        }

        val d = raw.copyOfRange(idx + 2, raw.size)
        val rpm = ((d[0].toInt() and 0xFF) shl 8) or (d[1].toInt() and 0xFF)
        val tpsVoltRaw = d[2].toInt() and 0xFF
        val tpsDegRaw = d[3].toInt() and 0xFF
        val tpsVolt = (tpsVoltRaw * 5.0) / 255.0
        val tpsAngle = (tpsDegRaw * 0.5 * 10.0).roundToInt() / 10.0

        return if (tblInt == 0x17) {
            // Pemetaan spesifik Vario 125 KZR (30400-KZRA-651)
            val ectTemp = if (d.size > 8) (d[8].toInt() and 0xFF) - 40 else 0
            val iatTemp = if (d.size > 9) (d[9].toInt() and 0xFF) - 40 else 0
            val battVolt = if (d.size > 10) (d[10].toInt() and 0xFF) / 10.0 else 0.0
            val mapKpa = if (d.size > 13) (d[13].toInt() and 0xFF) else 0
            val o2Raw = if (d.size > 14) (d[14].toInt() and 0xFF) else 140
            val injRaw = if (d.size > 15) (d[15].toInt() and 0xFF) else 0
            val ignRaw = if (d.size > 16) (d[16].toInt() and 0xFF) else 0

            val afr = if (o2Raw in 80..220) o2Raw / 10.0 else 14.7
            val ftPercent = (((afr - 14.7) / 14.7) * 100.0 * 10.0).roundToInt() / 10.0
            val injMs = (injRaw * 0.1 * 10.0).roundToInt() / 10.0
            val ignDeg = if (ignRaw > 0) (ignRaw * 0.5) - 10.0 else 12.0

            HondaLiveData(
                ecuProfile = detectedProfile,
                rpm = rpm,
                tpsVolt = tpsVolt,
                tpsAngle = tpsAngle,
                ectTemp = ectTemp,
                iatTemp = iatTemp,
                mapKpa = mapKpa,
                batteryVolt = battVolt,
                afr = afr,
                fuelTrimPercent = ftPercent,
                ignitionAdv = ignDeg,
                injPulseMs = injMs,
                rawHex = "TBL 17: $hexStr"
            )
        } else {
            // Pemetaan standar Honda K-Line tabel 0x11 & 0x10 (BeAT eSP, Scoopy, Vario 150, CB150R)
            val ectTemp = if (d.size > 5) (d[5].toInt() and 0xFF) - 40 else 0
            val iatTemp = if (d.size > 7) (d[7].toInt() and 0xFF) - 40 else 0
            val mapKpa = if (d.size > 9) (d[9].toInt() and 0xFF) else 0
            val battVolt = if (d.size > 11) (d[11].toInt() and 0xFF) / 10.0 else 0.0
            val o2Raw = if (d.size > 12) (d[12].toInt() and 0xFF) else 147
            val afr = if (o2Raw in 80..220) o2Raw / 10.0 else 14.7
            val ftPercent = (((afr - 14.7) / 14.7) * 100.0 * 10.0).roundToInt() / 10.0

            HondaLiveData(
                ecuProfile = detectedProfile,
                rpm = rpm,
                tpsVolt = tpsVolt,
                tpsAngle = tpsAngle,
                ectTemp = ectTemp,
                iatTemp = iatTemp,
                mapKpa = mapKpa,
                batteryVolt = battVolt,
                afr = afr,
                fuelTrimPercent = ftPercent,
                ignitionAdv = 12.0,
                injPulseMs = 2.4,
                rawHex = "TBL ${String.format("%02X", tblInt)}: $hexStr"
            )
        }
    }

    fun readDtcList(): List<DtcItem> {
        // Baca tabel histori & aktif DTC Honda (0x73 / 0x74)
        val cmd = byteArrayOf(0x72, 0x05, 0x73, 0x01, 0x15)
        val raw = sendAndReceiveWithoutEcho(cmd, 150)
        val list = mutableListOf<DtcItem>()

        val idx = findEcuResponseIndex(raw, 0x73, 0x01)
        if (idx != -1 && raw.size > idx + 3) {
            for (i in (idx + 2) until (raw.size - 1)) {
                val b = raw[i].toInt() and 0xFF
                if (b in 1..99) {
                    list.add(DtcItem("MIL $b", decodeHondaMil(b)))
                }
            }
        }
        return list
    }

    private fun decodeHondaMil(mil: Int): String = when (mil) {
        1 -> "Sensor MAP (Tekanan Udara Manifold)"
        7 -> "Sensor ECT / EOT (Suhu Mesin)"
        8 -> "Sensor TP / TPS (Bukaan Gas)"
        9 -> "Sensor IAT (Suhu Udara Masuk)"
        12 -> "Injektor Bahan Bakar"
        21 -> "Sensor O2 (Oksigen Knalpot)"
        29 -> "IACV (Katup Langsam)"
        33 -> "EEPROM ECU / Memori Internal"
        52 -> "Sensor CKP (Crankshaft Position)"
        54 -> "Sensor Bank Angle (Kemiringan)"
        else -> "Kode Gangguan Sistem PGM-FI ($mil)"
    }

    fun clearDtc(): Boolean {
        val resetCmd = byteArrayOf(0x72, 0x05, 0x60, 0x00, 0x29)
        val resp = sendAndReceiveWithoutEcho(resetCmd, 160)
        return resp.isNotEmpty()
    }

    fun applyKzrTrimAdjustment(fuelOffsetPercent: Int, ignOffsetDeg: Int, rpmLimit: Int): String {
        // Simulasi penyusunan paket trim & checksum Honda K-Line sebelum write EEPROM
        val fByte = (fuelOffsetPercent + 50).coerceIn(0, 100).toByte()
        val iByte = (ignOffsetDeg + 15).coerceIn(0, 30).toByte()
        val rHigh = ((rpmLimit shr 8) and 0xFF).toByte()
        val rLow = (rpmLimit and 0xFF).toByte()
        val payload = byteArrayOf(0x72, 0x08, 0x7B, fByte, iByte, rHigh, rLow)
        val sum = payload.sumOf { it.toInt() and 0xFF }
        val cs = ((0x100 - (sum and 0xFF)) and 0xFF).toByte()
        val packet = payload + cs
        sendAndReceiveWithoutEcho(packet, 180)
        return packet.joinToString(" ") { String.format("%02X", it) }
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
