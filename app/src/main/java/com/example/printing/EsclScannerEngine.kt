package com.example.printing

import android.content.Context
import com.example.data.model.DiscoveredScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Native eSCL / AirScan Network Scanner Client.
 * Directly communicates with HP All-in-One / HP Smart Tank / Canon / Epson Wi-Fi MFPs
 * over local Wi-Fi without requiring HP Smart or any third-party app.
 */
class EsclScannerEngine(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun testConnection(scanner: DiscoveredScanner): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = buildBaseUrl(scanner)
            val req = Request.Builder().url("$base/ScannerCapabilities").get().build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) error("Scanner returned HTTP ${res.code}")
                val xml = res.body?.string().orEmpty()
                val model = Regex("<pwg:MakeAndModel>(.*?)</pwg:MakeAndModel>")
                    .find(xml)?.groupValues?.getOrNull(1) ?: scanner.name
                "Connected to $model"
            }
        }
    }

    /**
     * Initiates an eSCL scan job on the physical flatbed or ADF scanner and downloads
     * all available scanned pages directly to local storage.
     */
    suspend fun scanPages(
        scanner: DiscoveredScanner,
        dpi: Int = 300,
        colorMode: String = "RGB24", // RGB24 or Grayscale8
        format: String = "image/jpeg", // image/jpeg or application/pdf
        inputSource: String = "Platen", // Platen (flatbed) or Feeder (ADF multi-page)
        outputDir: File
    ): Result<List<File>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = buildBaseUrl(scanner)
            val scanSettingsXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <scan:ScanSettings xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03"
                                   xmlns:pwg="http://www.pwg.org/schemas/2010/12/sm">
                    <pwg:Version>2.0</pwg:Version>
                    <pwg:ScanRegions>
                        <pwg:ScanRegion>
                            <pwg:ContentRegionUnits>escl:ThreeHundredthsOfInches</pwg:ContentRegionUnits>
                            <pwg:XOffset>0</pwg:XOffset>
                            <pwg:YOffset>0</pwg:YOffset>
                            <pwg:Width>2480</pwg:Width>
                            <pwg:Height>3508</pwg:Height>
                        </pwg:ScanRegion>
                    </pwg:ScanRegions>
                    <scan:InputSource>$inputSource</scan:InputSource>
                    <scan:ColorMode>$colorMode</scan:ColorMode>
                    <scan:XResolution>$dpi</scan:XResolution>
                    <scan:YResolution>$dpi</scan:YResolution>
                    <pwg:DocumentFormat>$format</pwg:DocumentFormat>
                </scan:ScanSettings>
            """.trimIndent()

            val createReq = Request.Builder()
                .url("$base/ScanJobs")
                .post(scanSettingsXml.toRequestBody("text/xml; charset=utf-8".toMediaType()))
                .build()

            val jobLocation = client.newCall(createReq).execute().use { res ->
                if (res.code !in 200..299) {
                    error("Scanner rejected scan job (HTTP ${res.code}). Ensure lid is closed or feeder has paper.")
                }
                res.header("Location")
                    ?: error("Scanner did not return a ScanJob Location URI")
            }

            val normalizedLocation = if (jobLocation.startsWith("http")) {
                jobLocation.trimEnd('/')
            } else {
                val scheme = if (scanner.isSecure) "https" else "http"
                "$scheme://${scanner.host}:${scanner.port}/${jobLocation.trimStart('/')}"
            }

            if (!outputDir.exists()) outputDir.mkdirs()
            val savedFiles = mutableListOf<File>()
            val ext = if (format.contains("pdf", ignoreCase = true)) "pdf" else "jpg"
            var pageIndex = 1

            while (pageIndex <= 50) {
                val nextReq = Request.Builder().url("$normalizedLocation/NextDocument").get().build()
                val done = client.newCall(nextReq).execute().use { docRes ->
                    when {
                        docRes.isSuccessful -> {
                            val bytes = docRes.body?.bytes() ?: ByteArray(0)
                            if (bytes.isNotEmpty()) {
                                val outFile = File(
                                    outputDir,
                                    "HP_Scan_${System.currentTimeMillis()}_p$pageIndex.$ext"
                                )
                                FileOutputStream(outFile).use { it.write(bytes) }
                                savedFiles.add(outFile)
                                pageIndex++
                                false
                            } else true
                        }
                        docRes.code == 404 -> true // No more pages in feeder/platen
                        else -> {
                            if (savedFiles.isNotEmpty()) true
                            else error("Scanner download failed (HTTP ${docRes.code})")
                        }
                    }
                }
                if (done || inputSource == "Platen") break
            }

            if (savedFiles.isEmpty()) error("No pages received from scanner.")
            savedFiles
        }
    }

    private fun buildBaseUrl(scanner: DiscoveredScanner): String {
        val scheme = if (scanner.isSecure) "https" else "http"
        val path = scanner.rootPath.trimEnd('/').let { if (it.startsWith("/")) it else "/$it" }
        return "$scheme://${scanner.host}:${scanner.port}$path"
    }
}
