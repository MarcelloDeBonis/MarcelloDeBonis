package io.github.marcellodebonis.telecomando;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Database dei telecomandi letto da assets/irdb.txt (vedi tools/build_irdb.py). */
public final class IrDatabase {

    /** Un codice di accensione da provare durante la ricerca automatica. */
    public static final class ScanCode {
        public final IrSignal signal;
        /** I telecomandi che contengono esattamente questo codice. */
        public final List<Device> devices = new ArrayList<>();

        ScanCode(IrSignal signal) {
            this.signal = signal;
        }
    }

    public final List<Device> devices = new ArrayList<>();
    private final Map<String, Device> byId = new HashMap<>();
    private final List<String> categories = new ArrayList<>();

    public static IrDatabase parse(InputStream in) throws IOException {
        IrDatabase db = new IrDatabase();
        Map<String, String> pool = new HashMap<>();
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16);
        Device current = null;
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isEmpty()) {
                continue;
            }
            if (line.charAt(0) == '@') {
                String[] f = line.substring(1).split("\t", 3);
                if (f.length < 3) {
                    current = null;
                    continue;
                }
                current = new Device(intern(pool, f[0]), intern(pool, f[1]), f[2]);
                db.devices.add(current);
                db.byId.put(current.id(), current);
                if (!db.categories.contains(current.category)) {
                    db.categories.add(current.category);
                }
                continue;
            }
            if (current == null) {
                continue;
            }
            String[] f = line.split("\t", 6);
            try {
                if (f.length == 6 && f[2].equals("P")) {
                    current.signals.add(IrSignal.parsed(intern(pool, f[0]), intern(pool, f[1]),
                            intern(pool, f[3]), (int) Long.parseLong(f[4], 16),
                            (int) Long.parseLong(f[5], 16)));
                } else if (f.length == 5 && f[2].equals("R")) {
                    current.signals.add(IrSignal.raw(intern(pool, f[0]), intern(pool, f[1]),
                            Integer.parseInt(f[3]), f[4]));
                }
            } catch (NumberFormatException ignored) {
                // riga malformata: si salta
            }
        }
        return db;
    }

    private static String intern(Map<String, String> pool, String s) {
        String known = pool.get(s);
        if (known != null) {
            return known;
        }
        pool.put(s, s);
        return s;
    }

    public Device byId(String id) {
        return id == null ? null : byId.get(id);
    }

    public List<String> categories() {
        return categories;
    }

    public List<String> brands(String category) {
        TreeSet<String> brands = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Device d : devices) {
            if (d.category.equals(category)) {
                brands.add(d.brand);
            }
        }
        return new ArrayList<>(brands);
    }

    public List<Device> models(String category, String brand) {
        List<Device> out = new ArrayList<>();
        for (Device d : devices) {
            if (d.category.equals(category) && d.brand.equalsIgnoreCase(brand)) {
                out.add(d);
            }
        }
        return out;
    }

    /** Cerca le parole della query in marca, modello e categoria. */
    public List<Device> search(String query, int limit) {
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        List<Device> out = new ArrayList<>();
        for (Device d : devices) {
            String text = (d.brand + " " + d.model + " " + d.category).toLowerCase(Locale.ROOT);
            boolean match = true;
            for (String w : words) {
                if (!text.contains(w)) {
                    match = false;
                    break;
                }
            }
            if (match) {
                out.add(d);
                if (out.size() >= limit) {
                    break;
                }
            }
        }
        return out;
    }

    /**
     * I codici di accensione distinti delle categorie indicate (null = tutte),
     * dal piu' diffuso al meno diffuso.
     */
    public List<ScanCode> powerCodes(Collection<String> cats) {
        Map<String, ScanCode> codes = new LinkedHashMap<>();
        for (Device d : devices) {
            if (cats != null && !cats.contains(d.category)) {
                continue;
            }
            for (IrSignal s : d.signals) {
                if (!s.isPower()) {
                    continue;
                }
                String sig = s.signature();
                ScanCode code = codes.get(sig);
                if (code == null) {
                    code = new ScanCode(s);
                    codes.put(sig, code);
                }
                if (code.devices.isEmpty() || code.devices.get(code.devices.size() - 1) != d) {
                    code.devices.add(d);
                }
            }
        }
        List<ScanCode> out = new ArrayList<>(codes.values());
        Collections.sort(out, new Comparator<ScanCode>() {
            @Override
            public int compare(ScanCode a, ScanCode b) {
                int byScore = popularity(b) - popularity(a);
                if (byScore != 0) {
                    return byScore;
                }
                // a parita' di diffusione, prima i protocolli noti
                return (a.signal.protocol == null ? 1 : 0) - (b.signal.protocol == null ? 1 : 0);
            }
        });
        return out;
    }

    /**
     * Quanto e' diffuso un codice: contano sia i telecomandi che lo usano sia,
     * con peso doppio, le marche diverse (un codice condiviso da tante marche
     * e' tipico dei produttori che fabbricano per conto terzi).
     */
    private static int popularity(ScanCode code) {
        Set<String> brands = new HashSet<>();
        for (Device d : code.devices) {
            brands.add(d.brand.toLowerCase(Locale.ROOT));
        }
        return 2 * brands.size() + code.devices.size();
    }

    /**
     * I telecomandi che potrebbero comandare il dispositivo che ha reagito a
     * {@code code}: prima quelli con lo stesso identico codice, poi quelli della
     * stessa famiglia (stesso protocollo e indirizzo); a parita', prima quelli
     * con piu' tasti.
     */
    public List<Device> compatible(ScanCode code) {
        final Set<Device> exact = new HashSet<>(code.devices);
        List<Device> out = new ArrayList<>(code.devices);
        String family = code.signal.family();
        if (family != null) {
            for (Device d : devices) {
                if (exact.contains(d)) {
                    continue;
                }
                for (IrSignal s : d.signals) {
                    if (family.equals(s.family())) {
                        out.add(d);
                        break;
                    }
                }
            }
        }
        Collections.sort(out, new Comparator<Device>() {
            @Override
            public int compare(Device a, Device b) {
                int byExact = (exact.contains(b) ? 1 : 0) - (exact.contains(a) ? 1 : 0);
                return byExact != 0 ? byExact : b.keyCount() - a.keyCount();
            }
        });
        return out;
    }
}
