package io.github.marcellodebonis.telecomando;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Impostazioni salvate: telecomando corrente, preferiti, ultimi profili compatibili. */
final class Prefs {

    private static final String CURRENT = "current";
    private static final String SAVED = "saved";
    private static final String COMPATIBLE = "compatible";

    private Prefs() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("telecomando", Context.MODE_PRIVATE);
    }

    static String current(Context context) {
        return prefs(context).getString(CURRENT, null);
    }

    /** Imposta il telecomando corrente e lo aggiunge a "I miei dispositivi". */
    static void select(Context context, Device device) {
        List<String> saved = saved(context);
        saved.remove(device.id());
        saved.add(0, device.id());
        prefs(context).edit()
                .putString(CURRENT, device.id())
                .putString(SAVED, join(saved))
                .apply();
    }

    static List<String> saved(Context context) {
        return split(prefs(context).getString(SAVED, ""));
    }

    static void removeSaved(Context context, String id) {
        List<String> saved = saved(context);
        saved.remove(id);
        SharedPreferences.Editor editor = prefs(context).edit().putString(SAVED, join(saved));
        if (id.equals(current(context))) {
            editor.remove(CURRENT);
        }
        editor.apply();
    }

    static List<String> compatible(Context context) {
        return split(prefs(context).getString(COMPATIBLE, ""));
    }

    static void setCompatible(Context context, List<Device> devices) {
        List<String> ids = new ArrayList<>();
        for (Device d : devices) {
            ids.add(d.id());
        }
        prefs(context).edit().putString(COMPATIBLE, join(ids)).apply();
    }

    private static String join(List<String> ids) {
        StringBuilder sb = new StringBuilder();
        for (String id : ids) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(id);
        }
        return sb.toString();
    }

    private static List<String> split(String value) {
        List<String> out = new ArrayList<>();
        for (String id : value.split("\n")) {
            if (!id.isEmpty()) {
                out.add(id);
            }
        }
        return out;
    }
}
