package com.asbar.speedpanel

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.util.UUID

class CarData(
    val rpm: Int?, val speed: Int?, val coolant: Int?, val oil: Int?,
    val maf: Double?, val mil: Boolean?, val codes: String
)

/** ELM327 Bluetooth (classic) reader. */
@SuppressLint("MissingPermission")
class Obd(private val device: BluetoothDevice,
          private val onData: (CarData) -> Unit,
          private val onStatus: (String) -> Unit) : Thread() {
    @Volatile private var running = true
    private var socket: BluetoothSocket? = null

    override fun run() {
        try {
            val s = device.createRfcommSocketToServiceRecord(
                UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
            socket = s
            s.connect()
            for (c in listOf("ATZ", "ATE0", "ATL0", "ATH0", "ATSP0")) send(c)
            send("0100")
            onStatus("OBD connected")
            var count = 0
            var mil: Boolean? = null
            var codes = ""
            while (running) {
                if (count % 20 == 0) {
                    mil = pid("01", 1)?.let { it[0] >= 128 }
                    codes = if (mil == true) readCodes() else ""
                }
                count++
                onData(CarData(
                    pid("0C", 2)?.let { (it[0] * 256 + it[1]) / 4 },
                    pid("0D", 1)?.get(0),
                    pid("05", 1)?.let { it[0] - 40 },
                    pid("5C", 1)?.let { it[0] - 40 },
                    pid("10", 2)?.let { (it[0] * 256 + it[1]) / 100.0 },
                    mil, codes))
                sleep(300)
            }
        } catch (e: Exception) {
            if (running) onStatus("OBD disconnected: dobara connect karein")
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun send(command: String): String {
        val s = socket!!
        s.outputStream.write((command + "\r").toByteArray())
        val reply = StringBuilder()
        while (true) {
            val b = s.inputStream.read()
            if (b < 0 || b.toChar() == '>') break
            reply.append(b.toChar())
        }
        return reply.toString()
    }

    private fun pid(id: String, size: Int): List<Int>? {
        for (line in send("01$id").split('\r', '\n')) {
            val hex = line.replace(" ", "")
            if (hex.startsWith("41$id") && hex.length >= 4 + size * 2) {
                return (0 until size).map {
                    hex.substring(4 + it * 2, 6 + it * 2).toIntOrNull(16) ?: return null
                }
            }
        }
        return null
    }

    // Raw jawab; code ko scanner app ya mechanic se confirm karein
    private fun readCodes() = send("03").trim().replace('\r', ' ')

    fun close() {
        running = false
        runCatching { socket?.close() }
    }
}
