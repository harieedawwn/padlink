package app.padlink.link.udp

import android.content.Context
import app.padlink.core.ParsedHost
import app.padlink.core.QrLinkParser
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/**
 * QR scanner backed by Google Play Services Code Scanner (no camera permission required).
 */
object UdpQrScanner {
    fun scan(
        context: Context,
        onResult: (ParsedHost) -> Unit,
        onInvalid: () -> Unit,
        onError: () -> Unit,
    ) {
        try {
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
            val scanner = GmsBarcodeScanning.getClient(context, options)
            scanner.startScan()
                .addOnSuccessListener { barcode ->
                    val raw = barcode.rawValue.orEmpty()
                    val parsed = QrLinkParser.parse(raw, allowBareIp = false)
                    if (parsed != null) {
                        onResult(parsed)
                    } else {
                        onInvalid()
                    }
                }
                .addOnFailureListener {
                    onError()
                }
        } catch (_: Throwable) {
            onError()
        }
    }
}
