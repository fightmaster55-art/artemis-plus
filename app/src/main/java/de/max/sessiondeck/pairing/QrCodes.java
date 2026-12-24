package de.max.sessiondeck.pairing;

import androidx.annotation.Nullable;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.nio.ByteBuffer;
import java.util.EnumMap;
import java.util.Map;

/** Reads a QR code from the brightness plane of a camera picture. */
final class QrCodes {
    private QrCodes() { }

    /** rowStride: bytes from one row to the next. The camera may cut the last row short after its last pixel. */
    @Nullable static String read(ByteBuffer plane, int width, int height, int rowStride) {
        byte[] rows = new byte[rowStride * height];
        plane.get(rows, 0, Math.min(plane.remaining(), rows.length));
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, true);
        hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");
        try {
            return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                    new PlanarYUVLuminanceSource(rows, rowStride, height, 0, 0, width, height, false))), hints).getText();
        } catch (ReaderException e) { return null; }   // no code in this picture
    }
}
