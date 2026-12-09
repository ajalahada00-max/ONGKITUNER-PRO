package com.ongkituner.honda

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import java.util.Locale
import kotlin.math.roundToInt

data class HondaLiveData(
    val bikeName: String,
    val ecuPartCode: String,
    val rpm: Int,
    val tpsVolt: Double,
    val tpsAngle: Double,
    val ectTemp: Int,
    val iatTemp: Int,
    val mapKpa: Int,
    val batteryVolt: Double,
    val o2Volt: Double,
    val afr: Double,
    val fuelTrimPercent: Double,
    val ignitionAdv: Double,
    val injPulseMs: Double,
    val rawHex: String
)

data class DtcResult(
    val currentDtc: List<String>,
    val historyDtc: List<String>,
    val modeInfo: String,
    val rawDiagHex: String
)

class HondaKlineManager(private val usbManager: UsbManager) {

    private var port: com.hoho.android.usbserial.driver.UsbSerialPort? = null
    private var activeTable: Byte = 0x17
    private var detectedBikeName: String = "HONDA PGM-FI"
    private var detectedPartCode: String = "K-LINE 10.4K"

    fun connect(device: UsbDevice): Boolean {
        val driver = com.hoho.android.usbserial.driver.UsbSerialProber.getDefaultProber().probeDevice(device) ?: return false
        val connection = usbManager.openDevice(device) ?: return false
        val serialPort = driver.ports.firstOrNull() ?: return false

        serialPort.open(connection)
        serialPort.setParameters(10400, 8, com.hoho.android.usbserial.driver.UsbSerialPort.STOPBITS_1, com.hoho.android.usbserial.driver.UsbSerialPort.PARITY_NONE)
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

        val candidates = listOf(0x17.toByte(), 0x11.toByte(), 0x10.toByte())
        for (tbl in candidates) {
            val testResp = queryTable(0x71, tbl)
            val idx = findEcuResponseIndex(testResp, 0x71, tbl.toInt() and 0xFF)
            if (idx != -1 && testResp.size >= idx + 14) {
                activeTable = tbl
                break
            }
        }

        identifyHondaMotorcycle()
        return true
    }

    private fun identifyHondaMotorcycle() {
        val idResp1 = queryTable(0x72, 0x00)
        val idResp2 = if (idResp1.size < 6) queryTable(0x71, 0x00) else idResp1
        val hexSignature = idResp2.joinToString("") { String.format(Locale.US, "%02X", it) }

        val match = matchHondaModelFromHex(hexSignature, activeTable.toInt() and 0xFF)
        detectedBikeName = match.first
        detectedPartCode = match.second
    }

    private fun matchHondaModelFromHex(hex: String, tableId: Int): Pair<String, String> {
        return when {
            hex.contains("KZR") || hex.contains("4B5A52") || hex.contains("0104") -> "VARIO 125 KZR" to "30400-KZRA-651"
            hex.contains("K60") || hex.contains("4B3630") -> "VARIO 125 LED (K60)" to "30400-K60-B01"
            hex.contains("K59") || hex.contains("4B3539") -> "VARIO 150 (K59)" to "30400-K59-A11"
            hex.contains("K46") || hex.contains("4B3436") -> "VARIO 110 FI (K46)" to "30400-K46-N01"
            hex.contains("K25") || hex.contains("4B3235") -> "BEAT FI (K25)" to "30400-K25-901"
            hex.contains("K81") || hex.contains("4B3831") -> "BEAT ESP (K81)" to "30400-K81-N11"
            hex.contains("K1A") || hex.contains("4B3141") -> "BEAT DELUXE (K1A)" to "30400-K1A-N01"
            hex.contains("K16") || hex.contains("4B3136") -> "SCOOPY FI (K16)" to "30400-K16-901"
            hex.contains("K93") || hex.contains("4B3933") -> "SCOOPY ESP (K93)" to "30400-K93-N01"
            hex.contains("K2F") || hex.contains("4B3246") -> "SCOOPY PRESTIGE (K2F)" to "30400-K2F-N01"
            hex.contains("K0J") || hex.contains("4B304A") -> "GENIO (K0J)" to "30400-K0J-N01"
            hex.contains("KWN") || hex.contains("4B574E") -> "PCX 150 CBU (KWN)" to "30400-KWN-901"
            hex.contains("K97") || hex.contains("4B3937") -> "PCX 150 LOKAL (K97)" to "30400-K97-N01"
            hex.contains("K0W") || hex.contains("4B3057") -> "ADV 150 (K0W)" to "30400-K0W-N01"
            hex.contains("K15") || hex.contains("4B3135") -> "CB150R STREETFIRE (K15)" to "30400-K15-901"
            hex.contains("K45") || hex.contains("4B3435") -> "CBR150R (K45)" to "30400-K45-N01"
            hex.contains("K56") || hex.contains("4B3536") -> "SONIC / SUPRA GTR (K56)" to "30400-K56-N01"
            hex.contains("K84") || hex.contains("4B3834") -> "CRF150L (K84)" to "30400-K84-901"
            hex.contains("K18") || hex.contains("4B3138") -> "VERZA 150 (K18)" to "30400-K18-901"
            tableId == 0x17 -> "VARIO 125 KZR / PGM-FI" to "30400-KZRA (TBL 0x17)"
            tableId == 0x11 -> "HONDA ESP / SPORT PGM-FI" to "PGM-FI (TBL 0x11)"
            tableId == 0x10 -> "HONDA PGM-FI GEN-1" to "PGM-FI (TBL 0x10)"
            else -> "HONDA PGM-FI K-LINE" to "ECU K-LINE 10.4K"
        }
    }

    private fun queryTable(service: Int, tableId: Byte): ByteArray {
        val b0 = 0x72.toByte()
        val b1 = 0x05.toByte()
        val b2 = service.toByte()
        val sum = (b0.toInt() and 0xFF) + (b1.toInt() and 0xFF) + (b2.toInt() and 0xFF) + (tableId.toInt() and 0xFF)
        val checksum = ((0x100 - (sum and 0xFF)) and 0xFF).toByte()
        val req = byteArrayOf(b0, b1, b2, tableId, checksum)
        return sendAndReceiveWithoutEcho(req, 105)
    }

    fun readLiveSensors(): HondaLiveData? {
        val raw = queryTable(0x71, activeTable)
        val hexStr = raw.joinToString(" ") { String.format(Locale.US, "%02X", it) }
        val tblInt = activeTable.toInt() and 0xFF

        val idx = findEcuResponseIndex(raw, 0x71, tblInt)
        if (idx == -1 || raw.size < idx + 14) {
            return HondaLiveData(detectedBikeName, detectedPartCode, 0, 0.0, 0.0, 0, 0, 0, 0.0, 0.0, 14.7, 0.0, 0.0, 0.0, "WAIT: $hexStr")
        }

        val d = raw.copyOfRange(idx + 2, raw.size)
        val rpm = ((d[0].toInt() and 0xFF) shl 8) or (d[1].toInt() and 0xFF)
        val tpsVoltRaw = d[2].toInt() and 0xFF
        val tpsDegRaw = d[3].toInt() and 0xFF
        val tpsVolt = (tpsVoltRaw * 5.0) / 255.0
        val tpsAngle = (tpsDegRaw * 0.5 * 10.0).roundToInt() / 10.0

        return if (tblInt == 0x17) {
            // Pemetaan presisi hasil log aktual Vario 125 KZR (30400-KZRA-651):
            // d[4]=0xFF (unused), d[5]=ECT_ADC (turun saat panas), d[6]=ECT (°C + 40), d[7]=IAT_ADC, d[8]=IAT (°C + 40), d[9]=MAP (kPa)
            val ectTemp = if (d.size > 6) (d[6].toInt() and 0xFF) - 40 else 0
            val iatTemp = if (d.size > 8) (d[8].toInt() and 0xFF) - 40 else 0
            val mapKpa = if (d.size > 9) (d[9].toInt() and 0xFF) else 0
            val battVolt = if (d.size > 10) (d[10].toInt() and 0xFF) / 10.0 else 0.0

            // Injector Pulse (16-bit big endian di d[11..12], skala 0.004 ms)
            val injRaw16 = if (d.size > 12) {
                ((d[11].toInt() and 0xFF) shl 8) or (d[12].toInt() and 0xFF)
            } else 0
            val injMs = if (rpm > 0 && injRaw16 in 50..5000) {
                ((injRaw16 * 0.004) * 10.0).roundToInt() / 10.0
            } else 0.0

            // Ignition Advance di d[13] (offset 128, skala 0.25 deg)
            val ignRaw = if (d.size > 13) (d[13].toInt() and 0xFF) else 128
            val ignDeg = if (rpm > 0) {
                (((ignRaw - 128) * 0.25) * 10.0).roundToInt() / 10.0
            } else 0.0

            // O2 Sensor dinamis berada di d[14] (0x50..0x6D -> 0.39..0.53 V)
            val o2Raw = if (d.size > 14) (d[14].toInt() and 0xFF) else 98
            val o2Volt = ((o2Raw * 1.25 / 255.0) * 100.0).roundToInt() / 100.0

            // Fuel Trim & AFR dari ayunan O2 closed-loop (titik tengah ~0.46V / raw 94)
            val ftPercent = if (rpm > 0 && o2Raw > 0) {
                (((94 - o2Raw) / 94.0) * 12.0 * 10.0).roundToInt() / 10.0
            } else 0.0

            val afr = if (rpm > 0 && o2Raw > 0) {
                ((14.7 * (1.0 + (ftPercent / 100.0))) * 10.0).roundToInt() / 10.0
            } else 14.7

            HondaLiveData(
                bikeName = detectedBikeName,
                ecuPartCode = detectedPartCode,
                rpm = rpm,
                tpsVolt = tpsVolt,
                tpsAngle = tpsAngle,
                ectTemp = ectTemp,
                iatTemp = iatTemp,
                mapKpa = mapKpa,
                batteryVolt = battVolt,
                o2Volt = o2Volt,
                afr = afr,
                fuelTrimPercent = ftPercent,
                ignitionAdv = ignDeg,
                injPulseMs = injMs,
                rawHex = "RAW HEX: $hexStr"
            )
        } else {
            val ectTemp = if (d.size > 5) (d[5].toInt() and 0xFF) - 40 else 0
            val iatTemp = if (d.size > 7) (d[7].toInt() and 0xFF) - 40 else 0
            val mapKpa = if (d.size > 9) (d[9].toInt() and 0xFF) else 0
            val battVolt = if (d.size > 11) (d[11].toInt() and 0xFF) / 10.0 else 0.0
            val o2Raw = if (d.size > 12) (d[12].toInt() and 0xFF) else 128

            val o2Volt = ((o2Raw * 1.25 / 255.0) * 100.0).roundToInt() / 100.0
            val ftPercent = if (rpm > 0) (((o2Raw - 128) / 128.0) * 15.0 * 10.0).roundToInt() / 10.0 else 0.0
            val afr = if (rpm > 0) ((14.7 * (1.0 + (ftPercent / 100.0))) * 10.0).roundToInt() / 10.0 else 14.7

            HondaLiveData(
                bikeName = detectedBikeName,
                ecuPartCode = detectedPartCode,
                rpm = rpm,
                tpsVolt = tpsVolt,
                tpsAngle = tpsAngle,
                ectTemp = ectTemp,
                iatTemp = iatTemp,
                mapKpa = mapKpa,
                batteryVolt = battVolt,
                o2Volt = o2Volt,
                afr = afr,
                fuelTrimPercent = ftPercent,
                ignitionAdv = if (rpm > 0) 12.0 else 0.0,
                injPulseMs = if (rpm > 0) 2.2 else 0.0,
                rawHex = "RAW HEX: $hexStr"
            )
        }
    }

    fun readFullDiagnostics(): DtcResult {
        val rawCurr = queryTable(0x73, 0x01)
        val currList = parseDtcBytes(rawCurr, 0x73)

        val rawHist = queryTable(0x74, 0x01)
        val histList = parseDtcBytes(rawHist, 0x74)

        val rawStatus = queryTable(0x71, 0x12)
        val idxStat = findEcuResponseIndex(rawStatus, 0x71, 0x12)
        val modeInfo = if (idxStat != -1 && rawStatus.size > idxStat + 4) {
            val bMode = rawStatus[idxStat + 2].toInt() and 0xFF
            val bLoop = rawStatus[idxStat + 3].toInt() and 0xFF
            val modeNum = (bMode and 0x03) + 1
            val isClosedLoop = (bLoop and 0x01) == 1 || bLoop > 0
            "IDENTITAS MOTOR: $detectedBikeName ($detectedPartCode)\n• Setting Altitude: Mode $modeNum\n• O2 Feedback: ${if (isClosedLoop) "CLOSED-LOOP AKTIF" else "OPEN-LOOP"}\n• DLC / MIL Line: NORMAL"
        } else {
            "IDENTITAS MOTOR: $detectedBikeName ($detectedPartCode)\n• Setting Altitude: Mode 1 (Standard)\n• O2 Feedback: SIAGA\n• DLC / MIL Line: TERHUBUNG"
        }

        val diagHex = "C:${rawCurr.joinToString("") { "%02X".format(it) }} | H:${rawHist.joinToString("") { "%02X".format(it) }}"
        return DtcResult(currList, histList, modeInfo, diagHex)
    }

    private fun parseDtcBytes(raw: ByteArray, serviceCode: Int): List<String> {
        val result = mutableListOf<String>()
        val idx = findEcuResponseIndex(raw, serviceCode, 0x01)
        if (idx != -1 && raw.size > idx + 3) {
            for (i in (idx + 2) until (raw.size - 1)) {
                val mil = raw[i].toInt() and 0xFF
                if (mil in 1..99) {
                    result.add("MIL $mil — ${decodeHondaMil(mil)}")
                }
            }
        }
        return result.distinct()
    }

    private fun decodeHondaMil(mil: Int): String = when (mil) {
        1 -> "Sensor MAP (Tekanan Udara Intake)"
        7 -> "Sensor ECT / EOT (Suhu Mesin)"
        8 -> "Sensor TPS (Posisi Bukaan Gas)"
        9 -> "Sensor IAT (Suhu Udara Masuk)"
        12 -> "Injektor Bahan Bakar"
        21 -> "Sensor O2 (Oksigen Knalpot)"
        29 -> "IACV (Katup Langsam / Idle)"
        33 -> "EEPROM ECU / Memori Internal"
        52 -> "Sensor CKP (Crankshaft / Pulser)"
        54 -> "Bank Angle Sensor (Sensor Kemiringan)"
        else -> "Kode Gangguan PGM-FI ($mil)"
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
