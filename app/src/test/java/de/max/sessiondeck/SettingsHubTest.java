package de.max.sessiondeck;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SettingsHubTest {
    @Test
    public void everyCategoryHasATopicAndEveryTopicExists() throws Exception {
        String xml = new String(Files.readAllBytes(Paths.get("src/main/res/xml/preferences.xml")), "UTF-8");
        Matcher m = Pattern.compile("<PreferenceCategory([^>]*)>").matcher(xml);
        Set<String> inXml = new HashSet<>(), inHub = new HashSet<>();
        while (m.find()) {
            Matcher k = Pattern.compile("android:key=\"(\\w+)\"").matcher(m.group(1));
            assertTrue("category without key: " + m.group(1), k.find());
            inXml.add(k.group(1));
        }
        for (SettingsHub.Topic t : SettingsHub.TOPICS) for (String c : t.categories) assertTrue(c + " twice", inHub.add(c));
        assertEquals(inXml, inHub);
        assertSame(SettingsHub.REST, SettingsHub.topicOf("category_from_upstream"));
        assertSame(SettingsHub.REST, SettingsHub.topicOf(null));
    }
}
