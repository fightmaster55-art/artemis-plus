package de.max.sessiondeck.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FileNamesTest {

    @Test
    public void cleansWhatWindowsRefuses() {
        assertEquals("Foto 1+2 ä.jpg", FileNames.clean("Foto 1+2 ä.jpg"));
        assertEquals("a_b_c_.txt", FileNames.clean("a/b\\c?.txt"));
        assertEquals("Screenshot 20_36.png", FileNames.clean("Screenshot 20:36.png"));
        assertEquals("bericht", FileNames.clean("bericht. . "));
        assertEquals("_CON.txt", FileNames.clean("CON.txt"));
        assertEquals("_com1 .log", FileNames.clean("com1 .log"));
        assertEquals("Console.txt", FileNames.clean("Console.txt"));
        assertEquals("film.PART_", FileNames.clean("film.PART"));
        assertEquals("ab.txt", FileNames.clean("a\u200bb.txt"));
        assertEquals("Datei", FileNames.clean(null));
        assertEquals("Datei", FileNames.clean(".."));
    }

    @Test
    public void shortensLongNamesKeepingTheEnding() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 150; i++) b.append("😀");
        String n = FileNames.clean(b + ".jpeg");
        assertTrue(n.length() <= FileNames.MAX);
        assertTrue(n.endsWith("😀.jpeg"));
        assertFalse(Character.isHighSurrogate(n.charAt(n.length() - 6)));
    }

    @Test
    public void sizes() {
        assertEquals("999 B", FileNames.size(999));
        assertEquals("3,4 MB", FileNames.size(3_400_000));
        assertEquals("1,0 MB", FileNames.size(999_900));
        assertEquals("107 GB", FileNames.size(107_374_182_400L));
    }
}
