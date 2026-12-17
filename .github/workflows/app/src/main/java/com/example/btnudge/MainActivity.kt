package com.example.btnudge

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class MainActivity : Activity() {
    companion object {
        private const val REQ_PERMS = 203
        private const val REQ_ENABLE_BT = 201
        private val SERVICE_UUID = UUID.fromString("00000003-0000-1000-8000-00805F9B34FB")
    }

    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    private val ui = Handler(Looper.getMainLooper())
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val devices = LinkedHashMap<String, BluetoothDevice>()
    private var selected: BluetoothDevice? = null
    private lateinit var bt: BluetoothAdapter
    private lateinit var statusView: TextView
    private lateinit var logView: TextView
    private lateinit var listView: ListView
    private lateinit var scanButton: Button
    private lateinit var serverButton: Button
    private lateinit var messageInput: EditText
    private lateinit var sendButton: Button
    private var serverOn = false
    private var serverSocket: BluetoothServerSocket? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> status("Scanning nearby devices…")
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    scanButton.text = "Scan Devices"
                    status("${devices.size} device(s) found")
                }
                BluetoothAdapter.ACTION_DEVICE_FOUND -> {
                    val d = if (Build.VERSION.SDK_INT >= 33)
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    d?.let { devices[it.address] = it; refreshList() }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bt = manager.adapter ?: run { toast("Bluetooth is not available"); finish(); return }

        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothAdapter.ACTION_DEVICE_FOUND)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(receiver, filter)

        requestNeededPermissions()
    }

    private fun requestNeededPermissions() {
        val needed = if (Build.VERSION.SDK_INT >= 31) arrayOf(
            Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT
        ).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION).filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()

        if (needed.isNotEmpty()) requestPermissions(needed, REQ_PERMS) else enableBluetoothIfNeeded()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == REQ_PERMS) enableBluetoothIfNeeded()
    }

    private fun enableBluetoothIfNeeded() {
        try {
            if (bt.isEnabled) status("Bluetooth ready")
            else startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE_BT)
        } catch (_: SecurityException) { toast("Bluetooth permission required") }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_ENABLE_BT && resultCode == RESULT_OK) status("Bluetooth ready")
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        statusView = TextView(this).apply { text = "Status: Starting…"; textSize = 16f }
        root.addView(statusView, LinearLayout.LayoutParams(match, wrap))
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scanButton = Button(this).apply { text = "Scan Devices" }
        serverButton = Button(this).apply { text = "Start Server" }
        top.addView(scanButton, LinearLayout.LayoutParams(0, wrap, 1f))
        top.addView(serverButton, LinearLayout.LayoutParams(0, wrap, 1f))
        root.addView(top)
        root.addView(TextView(this).apply { text = "Nearby devices (select a device):"; textSize = 14f })
        listView = ListView(this)
        root.addView(listView, LinearLayout.LayoutParams(match, 0, 1f))
        messageInput = EditText(this).apply { hint = "Message to paired device" }
        root.addView(messageInput)
        sendButton = Button(this).apply { text = "Send to selected paired device" }
        root.addView(sendButton)
        logView = TextView(this).apply { textSize = 11f; typeface = android.graphics.Typeface.MONOSPACE }
        root.addView(ScrollView(this).apply { addView(logView) },
            LinearLayout.LayoutParams(match, dp(140)))
        setContentView(root)

        scanButton.setOnClickListener { scanDevices() }
        serverButton.setOnClickListener { toggleServer() }
        sendButton.setOnClickListener { sendMessage() }
        listView.setOnItemClickListener { _, _, position, _ ->
            selected = devices.values.toList().getOrNull(position)
            selected?.let { device ->
                status("Selected: ${safeName(device)}")
                try {
                    if (device.bondState != BluetoothDevice.BOND_BONDED) {
                        device.createBond()
                        log("One pairing request sent for ${safeName(device)}; approve it on both devices.")
                    } else log("Device is already paired.")
                } catch (_: SecurityException) { toast("Bluetooth permission required") }
            }
        }
    }

    private fun scanDevices() {
        try {
            if (bt.isDiscovering) {
                bt.cancelDiscovery()
                scanButton.text = "Scan Devices"
            } else {
                devices.clear()
                refreshList()
                bt.startDiscovery()
                scanButton.text = "Stop Scan"
            }
        } catch (_: SecurityException) { toast("Bluetooth scan permission required") }
    }

    private fun refreshList() {
        val labels = devices.values.map { "${safeName(it)} • ${it.address}" }
        ui.post { listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels) }
    }

    private fun toggleServer() {
        if (serverOn) {
            serverOn = false
            try { serverSocket?.close() } catch (_: Exception) {}
            serverButton.text = "Start Server"
            log("Server stopped")
            return
        }
        serverOn = true
        serverButton.text = "Stop Server"
        Thread {
            try {
                serverSocket = bt.listenUsingRfcommWithServiceRecord("BT-Nudge", SERVICE_UUID)
                status("Server listening; connect from another BT-Nudge app")
                while (serverOn) {
                    val socket = serverSocket?.accept() ?: break
                    Thread {
                        try {
                            socket.inputStream.bufferedReader().forEachLine { log("Received: $it") }
                        } catch (e: Exception) { log("Connection ended: ${e.message}") }
                        finally { try { socket.close() } catch (_: Exception) {} }
                    }.start()
                }
            } catch (e: Exception) {
                log("Server error: ${e.message}")
            } finally { serverOn = false; ui.post { serverButton.text = "Start Server" } }
        }.start()
    }

    private fun sendMessage() {
        val device = selected ?: run { toast("Select a device first"); return }
        val message = messageInput.text.toString().trim()
        if (message.isEmpty()) { toast("Enter a message"); return }
        Thread {
            var socket: BluetoothSocket? = null
            try {
                if (device.bondState != BluetoothDevice.BOND_BONDED) {
                    log("Pair with this device first.")
                    return@Thread
                }
                bt.cancelDiscovery()
                socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
                socket.connect()
                socket.outputStream.write((message + "\n").toByteArray(Charsets.UTF_8))
                socket.outputStream.flush()
                log("Message sent to ${safeName(device)}")
            } catch (e: Exception) {
                log("Send failed. The other device must run this app's server: ${e.message}")
            } finally { try { socket?.close() } catch (_: Exception) {} }
        }.start()
    }

    private fun safeName(device: BluetoothDevice): String =
        try { device.name?.takeIf { it.isNotBlank() } ?: "Unknown device" }
        catch (_: SecurityException) { "Unknown device" }

    private fun status(message: String) = ui.post { statusView.text = "Status: $message" }
    private fun log(message: String) = ui.post {
        logView.text = "${clock.format(Date())}  $message\n${logView.text}".take(8000)
    }
    private fun toast(message: String) = ui.post {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        serverOn = false
        try { serverSocket?.close() } catch (_: Exception) {}
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
    }
}
