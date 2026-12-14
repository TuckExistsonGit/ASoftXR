package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.Test;

public class BrandTest {
    private static File app() {
        for (String p : new String[] {"src/main", "app/src/main"}) {
            File f = new File(p);
            if (f.isDirectory()) {
                return f;
            }
        }
        throw new IllegalStateException("src/main not found from " + new File(".").getAbsolutePath());
    }

    @Test
    public void theNameNeverContainsIOS() {
        assertFalse(Brand.NAME.contains("iOS"));
        assertEquals("ASoftware", Brand.NAME);
    }

    @Test
    public void theLauncherLabelIsTheBrandName() throws IOException {
        String xml = new String(Files.readAllBytes(new File(app(), "res/values/strings.xml").toPath()), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("<string name=\"app_name\">([^<]*)</string>").matcher(xml);
        assertTrue("strings.xml has no app_name", m.find());
        assertEquals(Brand.NAME, m.group(1));
        String manifest = new String(Files.readAllBytes(new File(app(), "AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
        assertTrue(manifest.contains("android:label=\"@string/app_name\""));
    }

    @Test
    public void taglineFollowsWhetherMacOSIsOnTheHome() {
        assertEquals("iOS and macOS on your Android phone", Brand.tagline(true));
        assertEquals("ASoftware is an Android app that runs iOS 27 and macOS on the phone itself.", Brand.sentence(true));
        assertEquals("ASoftware is an Android app that runs iOS 27 on the phone itself.", Brand.sentence(false));
        assertEquals("iOS on your Android phone", Brand.tagline(false));
        assertEquals(Brand.tagline(Brand.MACOS_ON_HOME), Brand.tagline());
        assertEquals("ASoftware: pairing", Brand.titled("pairing"));
    }

    /** The shown text that is allowed to say "ASoftware iOS" still: another product's name, a parsed text, an engine name (TEXT-AUDIT.md). */
    private static boolean allowed(String file, String line) {
        return file.equals("Guest.java") && (line.contains("\"-name\"") || line.contains("ASoftware watchOS"))   // QEMU -name values
                || file.equals("Installer.java") && line.contains("not an ASoftware iOS bundle")                  // matched by OwnAnswer
                || file.equals("RootedBootScreen.java") && line.contains("boot screen")                          // SurfaceFlinger layer names
                || file.equals("OwnAnswer.java") && line.contains("not an ASoftware iOS setup file")              // the Windows version's file
                || file.equals("SetupActivity.java") && line.contains("ASoftware iOS");                           // the Windows product's name
    }

    @Test
    public void noShownTextSpellsTheOldNameOut() throws IOException {
        List<String> bad = new ArrayList<>();
        try (Stream<java.nio.file.Path> files = Files.walk(new File(app(), "java").toPath())) {
            for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) files.filter(x -> x.toString().endsWith(".java"))::iterator) {
                String name = p.getFileName().toString();
                int n = 0;
                for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                    n++;
                    String t = line.trim();
                    if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) {
                        continue;
                    }
                    if (line.contains("ASoftware iOS") && !allowed(name, line)) {
                        bad.add(name + ":" + n + ": " + t);
                    }
                }
            }
        }
        for (String x : Files.readAllLines(new File(app(), "AndroidManifest.xml").toPath(), StandardCharsets.UTF_8)) {
            assertFalse(x, x.contains("ASoftware iOS") && x.contains("label"));
        }
        assertTrue("use Brand.NAME instead of spelling the name out: " + bad, bad.isEmpty());
    }

    @Test
    public void everyNotificationUsesTheOneColourMark() throws IOException {
        List<String> bad = new ArrayList<>();
        try (Stream<java.nio.file.Path> files = Files.walk(new File(app(), "java").toPath())) {
            for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) files.filter(x -> x.toString().endsWith(".java"))::iterator) {
                int n = 0;
                for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                    n++;
                    if (line.contains(".setSmallIcon(") && !line.contains("R.drawable.ic_stat_asoft")) {
                        bad.add(p.getFileName() + ":" + n);
                    }
                }
            }
        }
        assertTrue("setSmallIcon must be R.drawable.ic_stat_asoft: " + bad, bad.isEmpty());
    }
}
