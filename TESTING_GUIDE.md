# EASY PRINT — Testing & Verification Guide

**App Name:** Easy Print (`EASY PRINT`)  
**Author:** Made By Mandeep  
**Package ID:** `com.aistudio.easyprint.mndpqr`  
**Architecture:** 100% Offline, Native Kotlin & Jetpack Compose, Zero Login, Zero Firebase, Zero Third-Party Print App Dependency

---

## 1. Automated Local JVM & Robolectric Tests

Run the automated test suite locally via Gradle:

```bash
./gradlew :app:testDebugUnitTest
```

Verified automated test coverage:
- **RFC 8010/8011 Binary IPP Codec (`EasyPrintProtocolTest`)**: Verifies binary framing of `Get-Printer-Attributes`, `Print-Job`, IPP status parsing, `job-id`, `job-state`, `job-impressions-completed`, HP printer model identification, and `media-empty` paper detection.
- **PWG Raster 5102.4 Encoder (`EasyPrintProtocolTest`)**: Validates 1796-byte big-endian `PwgRaster` headers and page range parsing.
- **Theme Screenshot Analyzer & Room Persistence (`ExampleRobolectricTest`)**: Verifies light/dark polarity extraction, contrast-safe palette generation from reference bitmaps, Room SQLite persistence, and app string resources.

---

## 2. Physical Device & Printer Verification Checklist

### A. Nearby Wi-Fi & HP All-in-One / Smart Tank Discovery
1. Connect Android phone and HP Smart Tank / IPP Everywhere printer to the **same local Wi-Fi network** (no internet access required).
2. Open **Printers** tab → tap **Refresh**.
3. Verify the HP printer appears with its model name, IP address, `Wi-Fi IPP` / `IPP Everywhere` badge, and live status.
4. For **HP Wi-Fi Direct**, connect phone Wi-Fi to `DIRECT-xx-HP ...`, tap **Add by IP** → **Use HP Wi-Fi Direct Preset (`192.168.223.1`)** → **Connect**.
5. Tap **Test** to generate and transmit the native EASY PRINT calibration test page.

### B. Direct USB OTG Printing
1. Connect printer to Android phone via a USB-A to USB-C OTG adapter.
2. Open **Printers** → filter **USB OTG** → tap **Refresh** → tap **Connect** and approve Android's USB Host permission prompt.
3. Verify IEEE-1284 model identification and send a PDF or Test Page directly over Bulk OUT transfer.

### C. Live Printing Progress, Error States & Cancellation
1. Start a multi-page PDF print job via **Direct Print**.
2. Observe real **DATA TRANSMISSION TO PRINTER** progress followed by **LIVE PHYSICAL PRINTER TELEMETRY** (`Get-Job-Attributes` polling) when supported by the printer.
3. Verify **Cancel Print Job** dispatches IPP `Cancel-Job` and logs status as `CANCELLED`.
4. Verify paper-out / offline errors display clear messages and allow **Retry Printing**.

### D. Offline Tools Verification (Enable Airplane Mode)
- **PDF Tools**: Open, rotate, delete, rearrange, extract, merge, split, compress, PDF → Image (JPG/PNG + Gallery), Image → PDF.
- **ID Card & Aadhaar Studio**: Import e-Aadhaar PDF (Smart Crop) or Front/Back images, adjust ISO CR80 mm size, preview A4 layout, save PDF locally.
- **3-Mode Scanner**: Test CameraX capture, flashlight, gallery import, 4-corner perspective warp, brightness/contrast, multi-page PDF, JPG/PNG, and HP eSCL Network Scanner.
- **Themes**: Switch Classic Professional, Modern Premium, Clean Minimal, Light/Dark, and upload a reference screenshot via **Theme Studio** to verify live UI token extraction and local Room persistence.
