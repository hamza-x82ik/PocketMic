package io.github.hamzax82ik.pocketmic

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import io.github.hamzax82ik.pocketmic.core.Connector
import io.github.hamzax82ik.pocketmic.core.Dial
import io.github.hamzax82ik.pocketmic.core.StreamSocket
import java.io.IOException
import java.net.Socket
import java.util.UUID

/** Connects to the PocketMic service on a paired laptop over Bluetooth Classic RFCOMM. */
@SuppressLint("MissingPermission") // The activity asks for BLUETOOTH_CONNECT; a refusal is handled below.
class BluetoothConnector(private val context: Context, private val address: String) : Connector {

    override fun connect(dial: Dial): Socket {
        try {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                ?: throw IOException("This phone has no Bluetooth.")
            if (!adapter.isEnabled) throw IOException("Bluetooth is turned off.")
            val device = adapter.getRemoteDevice(address)
            if (device.bondState != BluetoothDevice.BOND_BONDED) {
                throw IOException("The laptop is not paired in the Bluetooth settings.")
            }
            // connect() can block for a long time. Closing the socket from another thread ends it.
            val socket = dial.own(device.createRfcommSocketToServiceRecord(SERVICE_UUID))
            try {
                socket.connect()
            } catch (e: IOException) {
                socket.close()
                throw e
            }
            return StreamSocket(socket.inputStream, socket.outputStream, socket)
        } catch (e: SecurityException) {
            throw IOException("Allow Nearby devices for PocketMic to use Bluetooth.", e)
        }
    }

    companion object {
        /** Must match BluetoothTransport.ServiceUuid in the Windows receiver. */
        val SERVICE_UUID: UUID = UUID.fromString("7d1f0b52-6c0e-4b7a-9f0a-3c5e8a21d465")

        /** Names and addresses of the devices paired in Android settings. */
        fun pairedDevices(context: Context): List<Pair<String, String>> = try {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
                .map { (it.name ?: it.address) to it.address }.sortedBy { it.first }
        } catch (_: SecurityException) {
            emptyList()
        }
    }
}
