package com.example.printing

import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrintJobOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Automatic Printer & Connection Diagnostics Engine.
 *
 * Performs REAL hardware & network checks (never simulated) and diagnoses:
 * - Printer not found / offline
 * - Incorrect IP address / subnet mismatch
 * - Android Wi-Fi Direct + Cellular routing conflict (192.168.223.1 root cause!)
 * - IPP / IPPS unavailable / self-signed TLS
 * - RAW 9100 / LPR 515 / WSD 3911 availability
 * - USB permission denied / USB OTG detached
 * - Bluetooth permission / unpaired / off
 * - Unsupported printer language / proprietary host-based driver limitation
 * - Document rendering failure / timeout / printer busy / paper empty / jam / door open
 */
class PrinterDiagnosticsEngine(
    private val wifiBinder: WifiNetworkBinder,
    private val protocolEngine: NetworkProtocolEngine,
    private val usbEngine: UsbPrinterEngine,
    private val bluetoothEngine: BluetoothPrinterEngine
) {
    data class DiagnosticCheck(
        val label: String,
        val passed: Boolean,
        val detail: String
    )

    data class DiagnosticReport(
        val headline: String,
        val summary: String,
        val checks: List<DiagnosticCheck>,
        val recommendedFixes: List<String>,
        val detectedSupportedFormats: List<String> = emptyList(),
        val reachablePorts: List<Int> = emptyList()
    )

    /**
     * Runs a live end-to-end hardware/network diagnostic against a specific printer.
     */
    suspend fun diagnosePrinter(printer: DiscoveredPrinter): DiagnosticReport = withContext(Dispatchers.IO) {
        val checks = mutableListOf<DiagnosticCheck>()
        val fixes = mutableListOf<String>()
        val openPorts = mutableListOf<Int>()
        var formats = printer.supportedFormats

        val driver = UniversalPrinterDrivers.selectBestDriverAndLanguage(printer, "application/pdf", PrintJobOptions())
        checks.add(
            DiagnosticCheck(
                label = "Driver & Language",
                passed = driver.limitationNote.isBlank(),
                detail = "${driver.driverName} (${driver.preferredLanguage.label})" +
                    if (driver.limitationNote.isNotBlank()) " — ${driver.limitationNote}" else ""
            )
        )
        if (driver.limitationNote.isNotBlank()) {
            fixes.add(driver.limitationNote)
        }

        when (printer.connectionType) {
            ConnectionType.USB_OTG -> {
                val attached = usbEngine.scanUsbPrinters().any {
                    it.usbDeviceName == printer.usbDeviceName ||
                        (it.usbVendorId == printer.usbVendorId && it.usbProductId == printer.usbProductId)
                }
                val hasPerm = if (attached) usbEngine.hasPermission(printer) else false
                checks.add(DiagnosticCheck("USB OTG Cable & Device", attached, if (attached) "Attached (${printer.usbDeviceName})" else "USB printer not detected"))
                checks.add(DiagnosticCheck("Android USB Host Permission", hasPerm, if (hasPerm) "Granted" else "Not granted yet"))
                if (!attached) {
                    fixes.add("Verify the USB OTG adapter is firmly seated and the printer is powered ON.")
                    fixes.add("Enable 'OTG Connection' in Android Settings if your phone disables OTG automatically.")
                } else if (!hasPerm) {
                    fixes.add("Tap Connect on the USB printer card and tap OK on the Android USB permission dialog.")
                }
            }

            ConnectionType.BLUETOOTH_SPP, ConnectionType.BLUETOOTH_BLE -> {
                val btOn = bluetoothEngine.isBluetoothEnabled()
                val hasPerm = bluetoothEngine.hasConnectPermission()
                checks.add(DiagnosticCheck("Bluetooth Radio", btOn, if (btOn) "Enabled" else "Bluetooth is OFF"))
                checks.add(DiagnosticCheck("Bluetooth Connect Permission", hasPerm, if (hasPerm) "Granted" else "Permission required"))
                checks.add(DiagnosticCheck("Bluetooth Address", printer.bluetoothAddress.isNotBlank(), printer.bluetoothAddress.ifBlank { "Missing MAC address" }))
                if (!btOn) fixes.add("Turn ON Bluetooth in Android Settings.")
                if (!hasPerm) fixes.add("Allow 'Nearby devices' Bluetooth permission for Easy Print.")
                if (btOn && hasPerm) {
                    fixes.add("Pair the thermal/label printer in Android Bluetooth settings (default PIN is usually 0000 or 1234) if connection refuses.")
                }
            }

            else -> {
                val net = wifiBinder.inspectLocalNetwork()
                checks.add(
                    DiagnosticCheck(
                        label = "Local Wi-Fi / Ethernet Link",
                        passed = net.hasWifiNetwork || net.hasEthernetNetwork,
                        detail = "${net.activeTransportLabel} • Phone IP: ${net.localIpv4 ?: "none"} • Gateway: ${net.gatewayIpv4 ?: "none"}"
                    )
                )
                if (net.isCellularDefault && !net.wifiHasInternet && net.hasWifiNetwork) {
                    checks.add(
                        DiagnosticCheck(
                            label = "Wi-Fi Direct Network Binding",
                            passed = true,
                            detail = "Mobile Data is default because Wi-Fi Direct has no internet — Easy Print binds sockets directly to Wi-Fi."
                        )
                    )
                }

                val ip = printer.ipAddress.trim()
                val phonePrefix = net.localIpv4?.let { WifiNetworkBinder.extractSlash24(it) }
                val printerPrefix = WifiNetworkBinder.extractSlash24(ip)
                val sameSubnet = phonePrefix != null && printerPrefix != null && phonePrefix == printerPrefix
                checks.add(
                    DiagnosticCheck(
                        label = "Subnet Match",
                        passed = sameSubnet,
                        detail = if (sameSubnet) {
                            "Phone (${net.localIpv4}) and Printer ($ip) are on the same subnet ($phonePrefix.x)"
                        } else {
                            "Subnet mismatch: Phone is ${net.localIpv4 ?: "disconnected"} while Printer IP is $ip"
                        }
                    )
                )

                val probePorts = listOf(631 to "IPP/IPPS", 443 to "IPPS/HTTPS", 9100 to "Raw Socket", 515 to "LPR/LPD", 3911 to "WSD", 80 to "HTTP")
                for ((port, label) in probePorts) {
                    if (ip.isNotBlank() && wifiBinder.isPortReachable(ip, port, timeoutMs = 1500)) {
                        openPorts.add(port)
                    }
                }
                checks.add(
                    DiagnosticCheck(
                        label = "Reachable Printer Ports",
                        passed = openPorts.isNotEmpty(),
                        detail = if (openPorts.isNotEmpty()) {
                            "Responding: ${openPorts.joinToString { p -> "$p (${probePorts.firstOrNull { it.first == p }?.second ?: "TCP"})" }}"
                        } else {
                            "No printer ports (631, 443, 9100, 515, 3911, 80) responded at $ip"
                        }
                    )
                )

                // Query live IPP/IPPS capabilities if 631, 443, or 80 is open
                var ippOk = false
                if (631 in openPorts || 443 in openPorts || 80 in openPorts) {
                    val ippResp = protocolEngine.queryIppAttributes(ip, 631, "/ipp/print", useTls = false, timeoutSec = 4)
                        ?: protocolEngine.queryIppAttributes(ip, 631, "/ipp/print", useTls = true, timeoutSec = 4)
                        ?: protocolEngine.queryIppAttributes(ip, 443, "/ipp/print", useTls = true, timeoutSec = 4)
                    if (ippResp != null) {
                        ippOk = true
                        formats = ippResp.getStrings("document-format-supported").ifEmpty { formats }
                        val reasons = ippResp.getStrings("printer-state-reasons").filterNot { it == "none" }
                        checks.add(
                            DiagnosticCheck(
                                label = "IPP Capabilities & Hardware Status",
                                passed = reasons.none { it.contains("empty", true) || it.contains("jam", true) || it.contains("open", true) },
                                detail = "Model: ${ippResp.getString("printer-make-and-model") ?: printer.model} • Formats: ${formats.joinToString().ifBlank { "default" }}" +
                                    if (reasons.isNotEmpty()) " • Alerts: ${reasons.joinToString()}" else " • Ready"
                            )
                        )
                        if (reasons.any { it.contains("media-empty", true) }) fixes.add("Load paper into the printer tray.")
                        if (reasons.any { it.contains("jam", true) }) fixes.add("Clear the paper jam inside the printer and press Resume.")
                        if (reasons.any { it.contains("door-open", true) || it.contains("cover-open", true) }) fixes.add("Close the printer ink/front access door.")
                    }
                }

                if (!net.hasWifiNetwork && !net.hasEthernetNetwork) {
                    fixes.add("Connect your phone to Wi-Fi or the printer's Wi-Fi Direct hotspot first.")
                } else if (!sameSubnet) {
                    if (ip.startsWith("192.168.223.")) {
                        fixes.add("192.168.223.1 only works when your phone is directly connected to the HP Wi-Fi Direct network (DIRECT-xx-HP Smart Tank 580-590).")
                        fixes.add("If the HP printer is on your home router instead, print a Printer Information Page (press 'i' button on HP Smart Tank) to check its actual router IP and tap Refresh.")
                    } else {
                        fixes.add("Connect phone and printer to the exact same Wi-Fi network (avoid Guest Wi-Fi or AP/Client Isolation).")
                    }
                } else if (openPorts.isEmpty()) {
                    fixes.add("Printer IP $ip did not accept connections on any print port. Restart the printer and confirm Wi-Fi Direct or Wireless light is solid blue.")
                    fixes.add("Temporarily disable 'Auto-switch to mobile data' / Private DNS / VPN in Android settings while connected to Wi-Fi Direct.")
                } else if (!ippOk && 9100 !in openPorts && 515 !in openPorts) {
                    fixes.add("IPP service did not return capabilities. Re-probe the printer in Printer Manager or enable AirPrint/IPP in the printer's Embedded Web Server (http://$ip).")
                }
            }
        }

        val allPassed = checks.all { it.passed }
        val headline = if (allPassed) {
            "Printer Ready — All Checks Passed"
        } else {
            checks.firstOrNull { !it.passed }?.label?.let { "Issue Detected: $it" } ?: "Printer Attention Required"
        }
        val summary = if (allPassed) {
            "${printer.name} is reachable and ready to print via ${driver.preferredLanguage.label}."
        } else {
            checks.filterNot { it.passed }.joinToString(" | ") { it.detail }
        }

        DiagnosticReport(
            headline = headline,
            summary = summary,
            checks = checks,
            recommendedFixes = fixes.distinct(),
            detectedSupportedFormats = formats,
            reachablePorts = openPorts
        )
    }

    companion object {
        /**
         * Pure troubleshooting classifier that maps any real print failure message + printer metadata
         * into a clear, non-generic explanation and concrete step-by-step fix list.
         */
        fun classifyPrintError(
            errorMessage: String,
            printer: DiscoveredPrinter?
        ): Pair<String, List<String>> {
            val msg = errorMessage.lowercase()
            return when {
                msg.contains("paper_empty") || msg.contains("media-empty") || msg.contains("no paper") ->
                    "Printer tray is out of paper." to listOf(
                        "Load A4 or matching paper neatly into the input tray.",
                        "Press the Resume button on the printer if its paper light is blinking, then tap Retry."
                    )

                msg.contains("jam") ->
                    "Paper jam reported by printer hardware." to listOf(
                        "Carefully remove jammed paper from the rear/front access path.",
                        "Close all covers and tap Retry."
                    )

                msg.contains("door") || msg.contains("cover") ->
                    "Printer access cover or ink door is open." to listOf(
                        "Close the printer front/ink-tank cover completely until it clicks.",
                        "Wait 5 seconds for the printhead to home, then tap Retry."
                    )

                msg.contains("0x040a") || msg.contains("document-format-not-supported") ->
                    "Printer firmware rejected the document language." to listOf(
                        "Run Printer Diagnostics to refresh supported formats (PWG Raster / URF / PCLm).",
                        "Try printing again so Easy Print converts automatically to a raster format supported by this model."
                    )

                msg.contains("usb permission") ->
                    "Android USB Host permission was denied or pending." to listOf(
                        "Tap Connect on the USB printer and select OK on the Android USB access prompt.",
                        "Unplug and re-plug the OTG cable if no system prompt appears."
                    )

                msg.contains("usb") && (msg.contains("disconnect") || msg.contains("not attached") || msg.contains("bulk transfer")) ->
                    "USB OTG printer connection was interrupted." to listOf(
                        "Verify the USB-B to OTG cable is firmly connected and the printer is powered ON.",
                        "Try a shorter/powered OTG adapter if bulk transfer drops mid-job."
                    )

                msg.contains("bluetooth") || msg.contains("rfcomm") || msg.contains("ble") ->
                    "Bluetooth printer link failed." to listOf(
                        "Turn ON Bluetooth and allow Nearby Devices permission.",
                        "Ensure the Bluetooth printer is powered ON, within 5 meters, and paired in Android Bluetooth settings."
                    )

                msg.contains("192.168.223.") || (printer?.connectionType == ConnectionType.WIFI_DIRECT && (msg.contains("connect") || msg.contains("timeout") || msg.contains("unreachable") || msg.contains("responded"))) ->
                    "Wi-Fi Direct printer (${printer?.ipAddress ?: "192.168.223.1"}) did not respond." to listOf(
                        "Confirm your phone Wi-Fi is currently connected to the printer's DIRECT-xx Wi-Fi network (Wi-Fi Direct light solid blue).",
                        "Disable 'Auto-switch to mobile data' or VPN temporarily so Android keeps the Wi-Fi Direct link alive.",
                        "If the printer is connected to your home router instead, press the printer's 'i' button to get its router IP and refresh Printers."
                    )

                msg.contains("timed out") || msg.contains("timeout") ->
                    "Communication timed out waiting for printer response." to listOf(
                        "Wake the printer from sleep mode and check its Wi-Fi / USB indicator.",
                        "Move closer to the printer or router and tap Retry."
                    )

                msg.contains("busy") || msg.contains("0x0507") ->
                    "Printer is currently busy processing another job." to listOf(
                        "Wait for the current page to finish printing on the device.",
                        "Tap Retry once the printer returns to Ready/Idle."
                    )

                msg.contains("rendering") || msg.contains("decode") ->
                    "Document could not be rendered for printing." to listOf(
                        "Verify the PDF or photo is not password-protected or corrupted.",
                        "Re-select the file or convert it via PDF Tools first."
                    )

                else ->
                    "Printer communication failed." to listOf(
                        "Tap Run Diagnostics in Printer Manager to inspect live Wi-Fi, ports, and supported protocols.",
                        "Confirm the printer is powered ON, has paper, and shares the same network or OTG/Bluetooth link."
                    )
            }
        }
    }
}
