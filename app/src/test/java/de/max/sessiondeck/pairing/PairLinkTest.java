package de.max.sessiondeck.pairing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.Collections;

/** The cases of Rubylight's own test in client/protocol/core/src/pairing_uri.rs. */
public class PairLinkTest {
    static final String FP = "0008101820283038404850586068707880889098a0a8b0b8c0c8d0d8e0e8f0f8";
    static final String GOOD = "rubylight://pair?v=1&host=192.168.4.2&port=47989&otp=4821&pass=a%26b%3Dc%20d&id=0123ABCD&fp=" + FP + "&name=Wohnzimmer-PC%20%C3%A4";

    @Test public void readsRubylightsLink() {
        PairLink l = PairLink.parse(GOOD);
        assertEquals("192.168.4.2:47989", l.address());
        assertEquals("4821", l.otp);
        assertEquals("a&b=c d", l.passphrase);
        assertEquals("0123ABCD", l.id);
        assertEquals("Wohnzimmer-PC ä", l.name);
        assertNotNull(PairLink.parse(GOOD.replace("pair?", "pair/?")));
        assertEquals("[fe80::1]:47989", PairLink.parse(GOOD.replace("192.168.4.2", "fe80%3A%3A1")).address());
    }

    @Test public void optionalKeysMayBeMissing() {
        PairLink l = PairLink.parse("rubylight://pair?v=1&host=pc&port=1&otp=1234&fp=" + FP.toUpperCase() + "&extra=x");
        assertEquals("", l.passphrase + l.id + l.name);
    }

    @Test public void refusesBrokenLinks() {
        String[][] bad = {{"v=1", "v=2"}, {"v=1&", ""}, {"otp=4821&", ""}, {"otp=4821", "otp="}, {"port=47989", "port=0"}, {"port=47989", "port=65536"},
                {"port=47989", "port=+80"}, {"port=47989&", ""}, {"host=192.168.4.2&", ""}, {"rubylight://", "https://"}, {"a%26b", "a%2"}, {"a%26b", "a%G6b"},
                {"a%26b", "a%FFb"}, {"&name=", "&otp=1&name="}, {FP, FP.substring(2)}, {FP, FP + "00"}, {"f8&", "zz&"},
                {"192.168.4.2", "192.168.4.2%252Eevil.example"}, {"192.168.4.2", "pc%2Fx"}, {"192.168.4.2", "me%40evil"}, {"192.168.4.2", "%5Bpc%5D"}};
        for (String[] b : bad) {
            String link = GOOD.replace(b[0], b[1]);
            assertNotEquals(b[0], GOOD, link);
            assertNull(link, PairLink.parse(link));
        }
        assertNull(PairLink.parse(null));
        assertNull(PairLink.parse(GOOD + "x".repeat(4096)));
    }

    @Test public void aNameCannotPassForAnotherLine() {
        assertEquals("PC 1.2.3.4", PairLink.parse(GOOD.replace("Wohnzimmer-PC%20%C3%A4", "PC%0A%E2%80%AE1.2.3.4")).name);
    }

    /** A camera picture with grey instead of black and white, the code in the middle, and rows longer than the picture. */
    static String throughCamera(String text, int pixel) throws Exception {
        BitMatrix code = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, Collections.singletonMap(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
        int w = 1280, h = 960, stride = 1344, x0 = (w - code.getWidth() * pixel) / 2, y0 = (h - code.getHeight() * pixel) / 2;
        ByteBuffer plane = ByteBuffer.allocateDirect(stride * (h - 1) + w);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int cx = Math.floorDiv(x - x0, pixel), cy = Math.floorDiv(y - y0, pixel);
            boolean in = cx >= 0 && cy >= 0 && cx < code.getWidth() && cy < code.getHeight();
            plane.put(y * stride + x, (byte) (!in ? 90 : code.get(cx, cy) ? 60 : 190));
        }
        return QrCodes.read(plane, w, h, stride);
    }

    @Test public void readsTheCodeFromACameraPicture() throws Exception {
        assertEquals(GOOD, throughCamera(GOOD, 4));   // about a third of the picture
        assertNull(QrCodes.read(ByteBuffer.allocate(640 * 480), 640, 480, 640));
    }
}
