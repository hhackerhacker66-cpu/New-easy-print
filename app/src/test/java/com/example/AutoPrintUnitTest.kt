package com.example

import com.example.autoprint.AutoPrintDocumentProcessor
import com.example.autoprint.CustomerPortalHtml
import com.example.autoprint.QrCodeGenerator
import com.example.data.model.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoPrintUnitTest {

    @Test
    fun appSettings_hasNoDefaultOrHardcodedShopName() {
        val defaults = AppSettings()
        assertEquals("", defaults.autoPrintShopName)
    }

    @Test
    fun qrCodeGenerator_encodesLocalServerUrlWithValidFinderPatterns() {
        val url = "http://192.168.1.42:8088/?t=0123456789abcdef0123456789abcdef"
        val matrix = QrCodeGenerator.encodeToMatrix(url)
        val n = matrix.size

        assertTrue("QR matrix size must be at least 21x21", n >= 21)
        assertEquals("QR matrix must be square", n, matrix[0].size)

        // Verify 7x7 finder outer borders & 3x3 centers at top-left, top-right, bottom-left
        val origins = listOf(0 to 0, 0 to (n - 7), (n - 7) to 0)
        for ((top, left) in origins) {
            for (dr in 0..6) {
                for (dc in 0..6) {
                    val isBorder = dr == 0 || dr == 6 || dc == 0 || dc == 6
                    val isCenter = dr in 2..4 && dc in 2..4
                    val expectedDark = isBorder || isCenter
                    assertEquals(
                        "Finder mismatch at ($top+$dr, $left+$dc)",
                        expectedDark,
                        matrix[top + dr][left + dc]
                    )
                }
            }
        }
    }

    @Test
    fun customerPortalHtml_displaysExactEscapedShopNameAndPayAtCounterOnly() {
        val ownerShopName = "Sharma <Print> & Copy \"Hub\""
        val html = CustomerPortalHtml.buildHtml(
            shopName = ownerShopName,
            token = "abcdef0123456789;alert(1)",
            settings = AppSettings(
                pricePerPageBw = 2.0,
                pricePerPageColor = 10.0,
                pricePassportSheet = 40.0,
                priceIdCardSheet = 25.0
            )
        )

        val expectedEscaped = "Sharma &lt;Print&gt; &amp; Copy &quot;Hub&quot;"
        assertTrue(html.contains("<title>$expectedEscaped — Auto Print</title>"))
        assertTrue(html.contains("id=\"shopNameHeader\">$expectedEscaped</div>"))
        assertFalse("Raw unescaped HTML tags must never appear", html.contains("<Print>"))
        assertTrue("Must display PAY AT COUNTER ONLY", html.contains("PAY AT COUNTER ONLY"))
        assertTrue("Session token must be restricted to hex chars", html.contains("const TOKEN = \"abcdef0123456789ae1\";"))
        assertFalse("Must not contain unsafe innerHTML usage", html.contains("innerHTML"))
        assertFalse("Must not include online payment gateways", html.lowercase().contains("razorpay"))
        assertFalse("Must not include Stripe checkout", html.lowercase().contains("stripe"))
    }

    @Test
    fun autoPrintDocumentProcessor_calculatesCounterPricesAccurately() {
        val settings = AppSettings(
            pricePerPageBw = 3.0,
            pricePerPageColor = 12.0,
            pricePassportSheet = 50.0,
            priceIdCardSheet = 30.0
        )

        assertEquals(
            18.0,
            AutoPrintDocumentProcessor.calculateTotalPrice("A4", "BW", pageCount = 3, copies = 2, settings = settings),
            0.001
        )
        assertEquals(
            48.0,
            AutoPrintDocumentProcessor.calculateTotalPrice("A4", "COLOR", pageCount = 4, copies = 1, settings = settings),
            0.001
        )
        assertEquals(
            100.0,
            AutoPrintDocumentProcessor.calculateTotalPrice("PASSPORT_PHOTO", "COLOR", pageCount = 1, copies = 2, settings = settings),
            0.001
        )
        assertEquals(
            30.0,
            AutoPrintDocumentProcessor.calculateTotalPrice("ID_CARD", "BW", pageCount = 1, copies = 1, settings = settings),
            0.001
        )
    }
}
