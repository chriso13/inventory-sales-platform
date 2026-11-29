package com.isp.common.web;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/** Every error code must exist in both languages, otherwise French users would see the English text. */
class MessageBundlesTest {

    private Set<String> keys(String file) throws Exception {
        Properties p = new Properties();
        try (InputStream in = getClass().getResourceAsStream("/" + file)) {
            assertThat(in).as(file).isNotNull();
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        Set<String> keys = new TreeSet<>();
        p.stringPropertyNames().forEach(keys::add);
        return keys;
    }

    @Test
    void englishAndFrenchHaveTheSameKeys() throws Exception {
        Set<String> en = keys("messages.properties");
        Set<String> fr = keys("messages_fr.properties");
        Set<String> missingInFr = new TreeSet<>(en);
        missingInFr.removeAll(fr);
        Set<String> missingInEn = new TreeSet<>(fr);
        missingInEn.removeAll(en);
        assertThat(missingInFr).as("keys missing in messages_fr.properties").isEmpty();
        assertThat(missingInEn).as("keys missing in messages.properties").isEmpty();
    }

    @Test
    void noMessageIsBlank() throws Exception {
        for (String file : new String[] {"messages.properties", "messages_fr.properties"}) {
            Properties p = new Properties();
            try (InputStream in = getClass().getResourceAsStream("/" + file)) {
                p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            p.forEach((k, v) -> assertThat(v.toString().trim()).as(file + " " + k).isNotEmpty());
        }
    }
}
