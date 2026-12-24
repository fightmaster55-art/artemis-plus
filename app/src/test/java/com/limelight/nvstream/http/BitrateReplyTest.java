package com.limelight.nvstream.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

// deck: what hosts answer to /bitrate
@Config(sdk = {33})
@RunWith(RobolectricTestRunner.class)
public class BitrateReplyTest {
    @Test public void applied() throws Exception {
        assertEquals("18000", NvHTTP.getXmlString("<?xml version=\"1.0\"?><root status_code=\"200\"><bitrate>18000</bitrate><updated>1</updated></root>", "bitrate", true));
    }

    @Test public void refusedOrUnknown() {
        for (String s : new String[]{"<root status_code=\"404\" status_message=\"No active session for this client\"><bitrate>0</bitrate></root>",
                "<root status_code=\"200\"><other>1</other></root>", ""}) {
            try { NvHTTP.getXmlString(s, "bitrate", true); fail(s); } catch (Exception expected) { }
        }
    }
}
