package com.cooperpay.sdk

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

@Composable
fun ZraQrBitmapImage(
    content: String,
    size: Dp = 160.dp,
    modifier: Modifier = Modifier,
) {
    val bitmap = remember(content) { generateQrBitmap(content, 512) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "ZRA Smart Invoice QR Code",
            modifier = modifier
                .size(size)
                .background(Color.White, RoundedCornerShape(10.dp))
                .padding(8.dp),
        )
    }
}

private fun generateQrBitmap(text: String, pixelSize: Int): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(text.ifBlank { "https://sandbox-vsdc.zra.org.zm" }, BarcodeFormat.QR_CODE, pixelSize, pixelSize)
    val pixels = IntArray(pixelSize * pixelSize)
    val dark = 0xFF1F1A17.toInt()
    val light = 0xFFFFFFFF.toInt()
    for (y in 0 until pixelSize) {
        val offset = y * pixelSize
        for (x in 0 until pixelSize) {
            pixels[offset + x] = if (matrix[x, y]) dark else light
        }
    }
    Bitmap.createBitmap(pixelSize, pixelSize, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, pixelSize, 0, 0, pixelSize, pixelSize)
    }
}.getOrNull()

@Composable
fun ZraSmartInvoiceReceiptCard(
    receipt: ZraFiscalReceipt,
    modifier: Modifier = Modifier,
) {
    val verifyUrl = receipt.qrVerificationUrl.ifBlank { "https://sandbox-vsdc.zra.org.zm" }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CooperOrangeSoft),
        border = BorderStroke(1.5.dp, CooperOrange),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "ZRA Smart Invoice Fiscal Receipt",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = CooperOrangeDeep,
            )
            Spacer(Modifier.height(10.dp))
            ZraQrBitmapImage(content = verifyUrl, size = 164.dp)
            Spacer(Modifier.height(12.dp))
            ReceiptKvRow("Receipt #", receipt.receiptNumber)
            ReceiptKvRow("TPIN / Branch", "${receipt.tpin} / ${receipt.branchId}")
            ReceiptKvRow("SDC ID", receipt.sdcId ?: "SANDBOX-SDC")
            ReceiptKvRow("Fiscal Sign", receipt.fiscalCode)
            receipt.totTaxAmt?.let { vat ->
                ReceiptKvRow("VAT (${receipt.vatCatCd ?: "A"})", "ZMW ${"%.2f".format(vat)}")
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = verifyUrl,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = CooperMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun ReceiptKvRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = CooperMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = CooperInk,
        )
    }
    HorizontalDivider(color = CooperBorder.copy(alpha = 0.6f))
}
