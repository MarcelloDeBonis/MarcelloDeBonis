package io.github.marcellodebonis.telecomando;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Carica il database una sola volta, in background. Da usare dal thread principale. */
final class Db {

    interface Callback {
        /** Chiamata sul thread principale; db e' null se il caricamento fallisce. */
        void onReady(IrDatabase db);
    }

    private static IrDatabase instance;
    private static boolean loading;
    private static final List<Callback> waiting = new ArrayList<>();

    private Db() {
    }

    static void load(Context context, Callback callback) {
        if (instance != null) {
            callback.onReady(instance);
            return;
        }
        waiting.add(callback);
        if (loading) {
            return;
        }
        loading = true;
        final Context app = context.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                IrDatabase db = null;
                try (InputStream in = app.getAssets().open("irdb.txt")) {
                    db = IrDatabase.parse(in);
                } catch (Exception ignored) {
                    // segnalato a chi aspetta con db == null
                }
                final IrDatabase result = db;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        instance = result;
                        loading = false;
                        List<Callback> callbacks = new ArrayList<>(waiting);
                        waiting.clear();
                        for (Callback c : callbacks) {
                            c.onReady(result);
                        }
                    }
                });
            }
        }, "irdb-loader").start();
    }
}
