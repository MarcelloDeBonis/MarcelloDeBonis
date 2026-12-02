package io.github.marcellodebonis.telecomando;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Verifica il database vero incluso nell'app (app/src/main/assets/irdb.txt). */
public class IrDatabaseTest {

    private static IrDatabase db;

    @BeforeClass
    public static void load() throws Exception {
        try (InputStream in = new FileInputStream("src/main/assets/irdb.txt")) {
            db = IrDatabase.parse(in);
        }
    }

    @Test
    public void databaseHasDevicesInEveryCategory() {
        assertTrue(db.devices.size() > 2000);
        assertTrue(db.categories().contains("TV"));
        for (String category : db.categories()) {
            assertFalse(category, db.brands(category).isEmpty());
        }
    }

    @Test
    public void deviceIdsAreUnique() {
        Set<String> ids = new HashSet<>();
        for (Device d : db.devices) {
            assertTrue(d.id(), ids.add(d.id()));
            assertSame(d, db.byId(d.id()));
        }
    }

    @Test
    public void everySignalCanBeTransmitted() {
        for (Device d : db.devices) {
            assertFalse(d.title(), d.signals.isEmpty());
            for (IrSignal s : d.signals) {
                IrEncoder.Frame f = s.frame(false);
                assertNotNull(d.title() + " / " + s.label, f);
                assertTrue(f.frequency >= 20000 && f.frequency <= 60000);
                long total = 0;
                for (int t : f.pattern) {
                    assertTrue(d.title() + " / " + s.label, t > 0);
                    total += t;
                }
                // ConsumerIrManager rifiuta trasmissioni piu' lunghe di 2 secondi
                assertTrue(d.title() + " / " + s.label, total < 2000000);
            }
        }
    }

    @Test
    public void canonicalKeysAreUniquePerDevice() {
        for (Device d : db.devices) {
            Set<String> keys = new HashSet<>();
            for (IrSignal s : d.signals) {
                if (!s.key.isEmpty() && s.key.charAt(0) != '+') {
                    assertTrue(d.title() + " / " + s.key, keys.add(s.key));
                }
            }
        }
    }

    @Test
    public void tvScanStartsWithTheMostCommonCodes() {
        List<IrDatabase.ScanCode> codes = db.powerCodes(Arrays.asList("TV", "Monitor",
                "Telecomandi universali TV"));
        assertTrue(codes.size() > 100);
        Set<String> first = new HashSet<>();
        for (IrDatabase.ScanCode c : codes.subList(0, 12)) {
            first.add(c.signal.signature());
        }
        assertTrue(first.toString(), first.contains("Samsung32:7:2"));
        assertTrue(first.toString(), first.contains("NEC:4:8"));
        assertTrue(first.toString(), first.contains("SIRC:1:15"));
        assertTrue(first.toString(), first.contains("RC5:0:c"));
        Set<String> all = new HashSet<>();
        for (IrDatabase.ScanCode c : codes) {
            assertTrue(c.signal.isPower());
            assertFalse(c.devices.isEmpty());
            assertTrue("codice duplicato", all.add(c.signal.signature()));
        }
        assertTrue(db.powerCodes(null).size() > codes.size());
    }

    @Test
    public void compatibleProfilesPutExactMatchesWithMostKeysFirst() {
        List<IrDatabase.ScanCode> codes = db.powerCodes(Arrays.asList("TV"));
        IrDatabase.ScanCode samsung = null;
        for (IrDatabase.ScanCode c : codes) {
            if (c.signal.signature().equals("Samsung32:7:2")) {
                samsung = c;
            }
        }
        assertNotNull(samsung);
        List<Device> profiles = db.compatible(samsung);
        assertTrue(profiles.size() >= samsung.devices.size());
        Device best = profiles.get(0);
        assertTrue(samsung.devices.contains(best));
        assertEquals("Samsung32:7:2", best.get("POWER").signature());
        assertNotNull(best.get("VOL_UP"));
        for (int i = 1; i < samsung.devices.size(); i++) {
            assertTrue(profiles.get(i - 1).keyCount() >= profiles.get(i).keyCount());
        }
    }

    @Test
    public void searchMatchesAllWords() {
        List<Device> found = db.search("samsung tv", 50);
        assertFalse(found.isEmpty());
        for (Device d : found) {
            String text = (d.brand + " " + d.model + " " + d.category).toLowerCase();
            assertTrue(text, text.contains("samsung") && text.contains("tv"));
        }
        assertTrue(db.search("zzzz-inesistente", 50).isEmpty());
    }
}
