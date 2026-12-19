package com.telebox.app.ui.auth

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

private const val QR_PIXEL_SIZE = 512

/**
 * Renders a Telegram `tg://login?token=...` payload as a scannable QR code.
 * ZXing encoding runs once per payload via [remember]; an empty payload shows a loader.
 */
@Composable
fun TeleBoxQrCode(
    content: String?,
    modifier: Modifier = Modifier
) {
    val bitmap = remember(content) {
        content?.takeIf { it.isNotBlank() }?.let(::encodeQrBitmap)
    }

    if (bitmap == null) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.fillMaxSize()
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 3.dp
            )
        }
        return
    }

    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = "Telegram login QR code",
        contentScale = ContentScale.Fit,
        modifier = modifier.fillMaxSize()
    )
}

private fun encodeQrBitmap(content: String): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, QR_PIXEL_SIZE, QR_PIXEL_SIZE)
    val bitmap = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.RGB_565)
    for (x in 0 until matrix.width) {
        for (y in 0 until matrix.height) {
            bitmap.setPixel(
                x,
                y,
                if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            )
        }
    }
    bitmap
}.getOrNull()
