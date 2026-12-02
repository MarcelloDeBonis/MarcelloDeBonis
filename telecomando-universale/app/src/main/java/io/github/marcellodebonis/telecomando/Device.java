package io.github.marcellodebonis.telecomando;

import java.util.ArrayList;

/** Un telecomando del database: categoria, marca, modello e relativi tasti. */
public final class Device {

    public final String category;
    public final String brand;
    public final String model;
    public final ArrayList<IrSignal> signals = new ArrayList<>();

    public Device(String category, String brand, String model) {
        this.category = category;
        this.brand = brand;
        this.model = model;
    }

    public String id() {
        return category + "\t" + brand + "\t" + model;
    }

    public String title() {
        return brand + " " + model;
    }

    /** Il segnale associato a un tasto canonico, oppure null. */
    public IrSignal get(String key) {
        for (int i = 0; i < signals.size(); i++) {
            IrSignal s = signals.get(i);
            if (s.key.equals(key)) {
                return s;
            }
        }
        return null;
    }

    /** Quanti tasti del telecomando principale sono disponibili. */
    public int keyCount() {
        int n = 0;
        for (int i = 0; i < signals.size(); i++) {
            String key = signals.get(i).key;
            if (!key.isEmpty() && key.charAt(0) != '+') {
                n++;
            }
        }
        return n;
    }
}
