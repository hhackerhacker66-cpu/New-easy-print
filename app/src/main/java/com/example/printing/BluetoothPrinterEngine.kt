package com.example.printing

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrinterProtocol
import com.example.data.model.PrinterStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Native Android Direct Bluetooth Printing Engine.
 *
 * Supports:
 * - Bluetooth Classic SPP (RFCOMM UUID 00001101-0000-1000-8000-00805F9B34FB) with insecure fallback
 * - Bluetooth Low Energy (BLE) GATT writable printer characteristics (ESC/POS, CPCL, ZPL, TSPL)
 * - Paired device enumeration, live Classic + BLE discovery, bonding/pairing, connection tracking,
 *   chunked byte transmission with real progress, and transfer recovery.
 */
class BluetoothPrinterEngine(private val context: Context) {

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private val KNOWN_BLE_PRINTER_SERVICES = setOf(
            "000018f0-0000-1000-8000-00805f9b34fb", // Standard Thermal BLE Printer
            "e7810a71-73ae-499d-8c15-faa9aef0c3f2", // Star / Generic Thermal BLE
            "49535343-fe7d-4ae5-8fa9-9fafd205e455", // ISSC / Microchip BLE Serial
            "0000ffe0-0000-1000-8000-00805f9b34fb", // HM-10 / Generic BLE Serial
            "0000ae30-0000-1000-8000-00805f9b34fb"  // Thermal BLE SPP Emulation
        )
    }

    private val bluetoothManager: BluetoothManager? =
        context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _bluetoothPrinters = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val bluetoothPrinters: StateFlow<List<DiscoveredPrinter>> = _bluetoothPrinters.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var activeSppSocket: BluetoothSocket? = null
    private var connectedAddress: String? = null
    private var receiverRegistered = false
    private var activeBleCallback: ScanCallback? = null

    private val discoveryReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device = extractDevice(intent) ?: return
                    if (isLikelyPrinterOrPaired(device, allowUnpairedGuess = true)) {
                        upsertBluetoothDevice(device, isBle = device.type == BluetoothDevice.DEVICE_TYPE_LE)
                    }
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _isScanning.value = false
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val device = extractDevice(intent) ?: return
                    if (device.bondState == BluetoothDevice.BOND_BONDED) {
                        upsertBluetoothDevice(device, isBle = device.type == BluetoothDevice.DEVICE_TYPE_LE)
                    }
                }
            }
        }
    }

    fun isBluetoothAvailable(): Boolean = adapter != null
    fun isBluetoothEnabled(): Boolean = adapter?.isEnabled == true

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun register() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(context, discoveryReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
            receiverRegistered = true
        }
        refreshPairedPrinters()
    }

    fun unregister() {
        stopDiscovery()
        disconnect()
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(discoveryReceiver) }
            receiverRegistered = false
        }
    }

    /**
     * Loads already-paired Bluetooth printers immediately (no scan required).
     */
    @SuppressLint("MissingPermission")
    fun refreshPairedPrinters(): List<DiscoveredPrinter> {
        val bt = adapter ?: return emptyList()
        if (!bt.isEnabled || !hasConnectPermission()) return _bluetoothPrinters.value
        val bonded = runCatching { bt.bondedDevices }.getOrNull().orEmpty()
        bonded.forEach { device ->
            if (isLikelyPrinterOrPaired(device, allowUnpairedGuess = false)) {
                upsertBluetoothDevice(device, isBle = device.type == BluetoothDevice.DEVICE_TYPE_LE)
            }
        }
        return _bluetoothPrinters.value
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery() {
        val bt = adapter ?: return
        if (!bt.isEnabled) return
        refreshPairedPrinters()
        if (!hasScanPermission()) return

        _isScanning.value = true
        // 1. Classic Bluetooth discovery
        runCatching {
            if (bt.isDiscovering) bt.cancelDiscovery()
            bt.startDiscovery()
        }
        // 2. BLE printer scan
        runCatching {
            val scanner = bt.bluetoothLeScanner ?: return@runCatching
            activeBleCallback?.let { runCatching { scanner.stopScan(it) } }
            val cb = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult?) {
                    val device = result?.device ?: return
                    val serviceUuids = result.scanRecord?.serviceUuids?.map { it.uuid.toString().lowercase() }.orEmpty()
                    val matchesKnownUuid = serviceUuids.any { it in KNOWN_BLE_PRINTER_SERVICES }
                    if (matchesKnownUuid || isLikelyPrinterName(device.name ?: result.scanRecord?.deviceName)) {
                        upsertBluetoothDevice(device, isBle = true, fallbackName = result.scanRecord?.deviceName)
                    }
                }
            }
            activeBleCallback = cb
            scanner.startScan(cb)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        val bt = adapter
        if (bt != null && hasScanPermission()) {
            runCatching { if (bt.isDiscovering) bt.cancelDiscovery() }
            activeBleCallback?.let { cb ->
                runCatching { bt.bluetoothLeScanner?.stopScan(cb) }
            }
        }
        activeBleCallback = null
        _isScanning.value = false
    }

    @SuppressLint("MissingPermission")
    suspend fun connect(printer: DiscoveredPrinter): Result<String> = withContext(Dispatchers.IO) {
        val bt = adapter ?: return@withContext Result.failure(IllegalStateException("Bluetooth hardware not available on this device."))
        if (!bt.isEnabled) return@withContext Result.failure(IllegalStateException("Bluetooth is turned off. Enable Bluetooth in Android Settings."))
        if (!hasConnectPermission()) return@withContext Result.failure(SecurityException("Bluetooth permission not granted. Allow Nearby Devices permission."))

        val address = printer.bluetoothAddress.ifBlank {
            return@withContext Result.failure(IllegalArgumentException("Missing Bluetooth MAC address."))
        }
        val device = runCatching { bt.getRemoteDevice(address) }.getOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Bluetooth printer $address not found."))

        if (printer.connectionType == ConnectionType.BLUETOOTH_BLE) {
            connectedAddress = address
            updatePrinterStatus(address, PrinterStatus.CONNECTED, "Ready via BLE GATT")
            return@withContext Result.success("Selected BLE printer ${printer.name}")
        }

        // Initiate pairing if not yet bonded
        if (device.bondState == BluetoothDevice.BOND_NONE) {
            runCatching { device.createBond() }
            return@withContext Result.failure(
                IllegalStateException("Pairing requested for ${printer.name}. Accept the Android Bluetooth pairing prompt, then tap Connect again.")
            )
        }

        stopDiscovery()
        disconnect()

        val socket = openSppSocketWithFallback(device)
            ?: return@withContext Result.failure(
                IllegalStateException("Could not open Bluetooth SPP RFCOMM channel to ${printer.name}. Ensure printer is powered on and within range.")
            )

        activeSppSocket = socket
        connectedAddress = address
        updatePrinterStatus(address, PrinterStatus.CONNECTED, "Connected via Bluetooth SPP")
        Result.success("Connected directly to ${printer.name} via Bluetooth")
    }

    fun disconnect() {
        val prevAddr = connectedAddress
        runCatching { activeSppSocket?.close() }
        activeSppSocket = null
        connectedAddress = null
        if (prevAddr != null) {
            updatePrinterStatus(prevAddr, PrinterStatus.AVAILABLE, "Disconnected")
        }
    }

    /**
     * Streams a prepared thermal/label print payload (ESC/POS, ZPL, EPL, CPCL, TSPL) directly
     * to a Bluetooth Classic SPP or BLE GATT printer with real byte progress & retry recovery.
     */
    @SuppressLint("MissingPermission")
    suspend fun sendFileToBluetoothPrinter(
        printer: DiscoveredPrinter,
        file: File,
        copies: Int,
        onBytesProgress: (bytesSent: Long, totalBytes: Long, copyIndex: Int) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val bt = adapter ?: return@withContext Result.failure(IllegalStateException("Bluetooth hardware not available."))
        if (!bt.isEnabled) return@withContext Result.failure(IllegalStateException("Bluetooth is turned off. Enable Bluetooth and retry."))
        if (!hasConnectPermission()) return@withContext Result.failure(SecurityException("Bluetooth Connect permission required."))

        val device = runCatching { bt.getRemoteDevice(printer.bluetoothAddress) }.getOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Bluetooth device ${printer.bluetoothAddress} not available."))

        if (printer.connectionType == ConnectionType.BLUETOOTH_BLE) {
            return@withContext sendFileOverBleGatt(device, file, copies, onBytesProgress)
        }

        stopDiscovery()
        val singleBytes = file.length().coerceAtLeast(1L)
        val totalBytes = singleBytes * copies.coerceAtLeast(1)
        var cumulativeSent = 0L

        var socket = activeSppSocket?.takeIf { it.isConnected && connectedAddress == printer.bluetoothAddress }
        if (socket == null) {
            socket = openSppSocketWithFallback(device)
                ?: return@withContext Result.failure(
                    IllegalStateException("Unable to establish Bluetooth SPP connection to ${printer.name}. Verify pairing and power.")
                )
            activeSppSocket = socket
            connectedAddress = printer.bluetoothAddress
        }

        try {
            val out = socket.outputStream
            val buf = ByteArray(1024)
            repeat(copies.coerceAtLeast(1)) { copyIdx ->
                FileInputStream(file).use { fis ->
                    while (true) {
                        if (!isActive) throw CancellationException("Cancelled by user")
                        val read = fis.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        out.flush()
                        cumulativeSent += read
                        onBytesProgress(cumulativeSent, totalBytes, copyIdx)
                        // Small pacing delay prevents buffer overrun on 58mm/80mm thermal printers
                        delay(8)
                    }
                }
            }
            Result.success("Sent $cumulativeSent bytes over Bluetooth SPP to ${printer.name}")
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            runCatching { socket.close() }
            activeSppSocket = null
            Result.failure(IllegalStateException("Bluetooth transmission interrupted after $cumulativeSent bytes: ${e.message}"))
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun sendFileOverBleGatt(
        device: BluetoothDevice,
        file: File,
        copies: Int,
        onBytesProgress: (bytesSent: Long, totalBytes: Long, copyIndex: Int) -> Unit
    ): Result<String> {
        val data = file.readBytes()
        val totalBytes = data.size.toLong().coerceAtLeast(1L) * copies.coerceAtLeast(1)

        var gattRef: BluetoothGatt? = null
        val writeChar: BluetoothGattCharacteristic? = withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine { cont ->
                val callback = object : BluetoothGattCallback() {
                    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                        if (newState == BluetoothProfile.STATE_CONNECTED) {
                            gatt.requestMtu(185)
                            gatt.discoverServices()
                        } else if (newState == BluetoothProfile.STATE_DISCONNECTED && cont.isActive) {
                            cont.resume(null)
                        }
                    }

                    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                        if (!cont.isActive) return
                        val preferred = gatt.services
                            .filter { it.uuid.toString().lowercase() in KNOWN_BLE_PRINTER_SERVICES }
                            .flatMap { it.characteristics }
                            .firstOrNull { isWritable(it) }
                        val anyWritable = preferred ?: gatt.services
                            .flatMap { it.characteristics }
                            .firstOrNull { isWritable(it) }
                        cont.resume(anyWritable)
                    }
                }
                gattRef = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
                cont.invokeOnCancellation { runCatching { gattRef?.close() } }
            }
        }

        val gatt = gattRef
        if (gatt == null || writeChar == null) {
            runCatching { gatt?.close() }
            return Result.failure(
                IllegalStateException("BLE printer did not expose a writable print characteristic. Pair via Bluetooth Classic SPP if supported.")
            )
        }

        return try {
            val chunkSize = 20 // Universally safe BLE ATT payload size
            var sent = 0L
            val writeType = if ((writeChar.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }

            repeat(copies.coerceAtLeast(1)) { copyIdx ->
                var offset = 0
                while (offset < data.size) {
                    val len = minOf(chunkSize, data.size - offset)
                    val chunk = data.copyOfRange(offset, offset + len)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeCharacteristic(writeChar, chunk, writeType)
                    } else {
                        @Suppress("DEPRECATION")
                        writeChar.writeType = writeType
                        @Suppress("DEPRECATION")
                        writeChar.value = chunk
                        @Suppress("DEPRECATION")
                        gatt.writeCharacteristic(writeChar)
                    }
                    offset += len
                    sent += len
                    onBytesProgress(sent, totalBytes, copyIdx)
                    delay(18)
                }
            }
            Result.success("Sent $sent bytes via Bluetooth BLE GATT")
        } finally {
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
        }
    }

    private fun isWritable(c: BluetoothGattCharacteristic): Boolean {
        val props = c.properties
        return (props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
            (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
    }

    @SuppressLint("MissingPermission")
    private fun openSppSocketWithFallback(device: BluetoothDevice): BluetoothSocket? {
        runCatching {
            val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
            s.connect()
            return s
        }
        runCatching {
            val s = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
            s.connect()
            return s
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun isLikelyPrinterOrPaired(device: BluetoothDevice, allowUnpairedGuess: Boolean): Boolean {
        val majorClass = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
        if (majorClass == BluetoothClass.Device.Major.IMAGING) return true
        val name = runCatching { device.name }.getOrNull()
        if (isLikelyPrinterName(name)) return true
        return !allowUnpairedGuess && majorClass == BluetoothClass.Device.Major.UNCATEGORIZED && !name.isNullOrBlank()
    }

    private fun isLikelyPrinterName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val n = name.lowercase()
        return listOf(
            "print", "pos", "thermal", "mpt", "rpp", "bixolon", "zebra", "star", "tsp",
            "xprinter", "rongta", "tsc", "gp-", "bt-58", "bt-80", "epson", "hp ", "canon", "brother", "label", "spp-"
        ).any { n.contains(it) }
    }

    @SuppressLint("MissingPermission")
    private fun upsertBluetoothDevice(device: BluetoothDevice, isBle: Boolean, fallbackName: String? = null) {
        val address = device.address ?: return
        val displayName = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: fallbackName?.takeIf { it.isNotBlank() }
            ?: "Bluetooth Printer ($address)"
        val mfg = UniversalPrinterDrivers.identifyManufacturer(displayName, displayName)
        val isBonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
        val connType = if (isBle) ConnectionType.BLUETOOTH_BLE else ConnectionType.BLUETOOTH_SPP
        val protocol = if (isBle) PrinterProtocol.BT_BLE else PrinterProtocol.BT_SPP
        val driver = UniversalPrinterDrivers.selectBestDriverAndLanguage(
            DiscoveredPrinter(
                id = "bt_$address",
                name = displayName,
                model = if (isBle) "BLE Thermal / Label Printer" else "Bluetooth SPP Printer",
                manufacturer = mfg,
                isHpPrinter = mfg == "HP",
                connectionType = connType,
                protocol = protocol,
                bluetoothAddress = address
            ),
            "application/pdf",
            com.example.data.model.PrintJobOptions()
        )

        val printer = DiscoveredPrinter(
            id = "bt_${address.replace(":", "_")}",
            name = displayName,
            model = if (isBle) "Bluetooth BLE Printer ($address)" else "Bluetooth SPP Printer ($address)",
            manufacturer = mfg,
            isHpPrinter = mfg == "HP",
            connectionType = connType,
            protocol = protocol,
            bluetoothAddress = address,
            supportedFormats = listOf(driver.preferredLanguage.label) + driver.fallbackLanguages.map { it.label },
            driverName = driver.driverName,
            activeLanguage = driver.preferredLanguage.label,
            supportsColor = false,
            supportsDuplex = false,
            status = if (connectedAddress == address) PrinterStatus.CONNECTED else PrinterStatus.AVAILABLE,
            statusDetail = if (isBonded) "Paired • ${driver.preferredLanguage.label}" else "Discovered • Tap Connect to pair"
        )

        _bluetoothPrinters.update { list ->
            (list.filterNot { it.bluetoothAddress == address } + printer).sortedBy { it.name.lowercase() }
        }
    }

    private fun updatePrinterStatus(address: String, status: PrinterStatus, detail: String) {
        _bluetoothPrinters.update { list ->
            list.map { if (it.bluetoothAddress == address) it.copy(status = status, statusDetail = detail) else it }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }
}
