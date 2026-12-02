package io.github.marcellodebonis.telecomando;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Schermata principale: il telecomando del dispositivo selezionato. */
public class MainActivity extends Activity implements IrSender.Listener {

    /** Tasti che continuano a inviare il comando finche' restano premuti. */
    private static final Set<String> REPEATING = new HashSet<>(Arrays.asList(
            "VOL_UP", "VOL_DOWN", "CH_UP", "CH_DOWN", "UP", "DOWN", "LEFT", "RIGHT"));
    private static final long REPEAT_INTERVAL_MS = 230;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<View> keyViews = new ArrayList<>();
    private IrSender sender;
    private IrDatabase db;
    private Device device;
    private boolean failureShown;
    private Runnable repeater;

    private View led;
    private TextView title;
    private TextView subtitle;
    private View loading;
    private View emptyState;
    private View remote;
    private TextView allKeys;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        sender = new IrSender(this, this);

        led = findViewById(R.id.led);
        title = findViewById(R.id.deviceTitle);
        subtitle = findViewById(R.id.deviceSubtitle);
        loading = findViewById(R.id.loading);
        emptyState = findViewById(R.id.emptyState);
        remote = findViewById(R.id.remote);
        allKeys = findViewById(R.id.btnAllKeys);

        findViewById(R.id.noIrBanner).setVisibility(sender.hasEmitter() ? View.GONE : View.VISIBLE);

        View.OnClickListener openPicker = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, DevicePickerActivity.class));
            }
        };
        View.OnClickListener openScan = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, ScanActivity.class));
            }
        };
        findViewById(R.id.btnDevices).setOnClickListener(openPicker);
        findViewById(R.id.btnEmptyChoose).setOnClickListener(openPicker);
        findViewById(R.id.btnEmptyScan).setOnClickListener(openScan);
        findViewById(R.id.btnMenu).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMenu(v);
            }
        });
        allKeys.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAllKeys();
            }
        });

        collectKeys((ViewGroup) remote);
        for (View key : keyViews) {
            wireKey(key);
        }

        Db.load(this, new Db.Callback() {
            @Override
            public void onReady(IrDatabase database) {
                if (isFinishing()) {
                    return;
                }
                db = database;
                if (db == null) {
                    Toast.makeText(MainActivity.this, R.string.db_error, Toast.LENGTH_LONG).show();
                }
                refresh();
            }
        });
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onPause() {
        stopRepeat();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopRepeat();
        sender.release();
        super.onDestroy();
    }

    /** Aggiorna la schermata in base al telecomando salvato nelle impostazioni. */
    private void refresh() {
        if (db == null) {
            loading.setVisibility(View.VISIBLE);
            emptyState.setVisibility(View.GONE);
            remote.setVisibility(View.GONE);
            title.setText(R.string.app_name);
            subtitle.setText(R.string.loading);
            return;
        }
        loading.setVisibility(View.GONE);
        device = db.byId(Prefs.current(this));
        if (device == null) {
            emptyState.setVisibility(View.VISIBLE);
            remote.setVisibility(View.GONE);
            title.setText(R.string.app_name);
            subtitle.setText(R.string.no_device);
            return;
        }
        emptyState.setVisibility(View.GONE);
        remote.setVisibility(View.VISIBLE);
        title.setText(device.title());
        subtitle.setText(device.category);
        for (View key : keyViews) {
            key.setEnabled(device.get((String) key.getTag()) != null);
        }
        allKeys.setText(getString(R.string.all_keys, device.signals.size()));
    }

    private void collectKeys(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getTag() instanceof String) {
                keyViews.add(child);
            } else if (child instanceof ViewGroup) {
                collectKeys((ViewGroup) child);
            }
        }
    }

    private void wireKey(View view) {
        final String key = (String) view.getTag();
        // Il comando parte al rilascio (click): cosi' scorrere la schermata
        // partendo da un tasto non invia nulla per sbaglio.
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                press(key);
            }
        });
        if (!REPEATING.contains(key)) {
            return;
        }
        // Tenendo premuto, volume/canali/frecce si ripetono fino al rilascio.
        view.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                startRepeat(key);
                return true; // niente click al rilascio
            }
        });
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    stopRepeat();
                }
                return false;
            }
        });
    }

    private void press(String key) {
        if (device != null) {
            transmit(device.get(key));
        }
    }

    private void transmit(IrSignal signal) {
        if (signal == null) {
            return;
        }
        sender.send(signal);
        led.animate().cancel();
        led.setAlpha(1f);
        led.animate().alpha(0.15f).setDuration(350).start();
    }

    private void startRepeat(final String key) {
        stopRepeat();
        repeater = new Runnable() {
            @Override
            public void run() {
                press(key);
                handler.postDelayed(this, REPEAT_INTERVAL_MS);
            }
        };
        handler.post(repeater);
    }

    private void stopRepeat() {
        if (repeater != null) {
            handler.removeCallbacks(repeater);
            repeater = null;
        }
    }

    @Override
    public void onSendFailed() {
        if (failureShown || isFinishing()) {
            return;
        }
        failureShown = true;
        Toast.makeText(this, sender.hasEmitter() ? R.string.send_failed : R.string.no_ir_short,
                Toast.LENGTH_LONG).show();
    }

    /** Elenco di tutti i tasti del telecomando, compresi quelli senza un tasto dedicato. */
    private void showAllKeys() {
        if (device == null) {
            return;
        }
        final List<IrSignal> signals = device.signals;
        List<String> labels = new ArrayList<>();
        for (IrSignal s : signals) {
            labels.add(s.displayLabel());
        }
        ListView list = new ListView(this);
        list.setAdapter(new ArrayAdapter<>(this, R.layout.row_simple, labels));
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                transmit(signals.get(position));
            }
        });
        new AlertDialog.Builder(this)
                .setTitle(device.title())
                .setView(list)
                .setPositiveButton(R.string.close, null)
                .show();
    }

    private void showMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, R.string.menu_scan);
        menu.getMenu().add(0, 2, 1, R.string.menu_choose);
        if (db != null && !compatibleDevices().isEmpty()) {
            menu.getMenu().add(0, 3, 2, R.string.menu_compatible);
        }
        menu.getMenu().add(0, 4, 3, R.string.menu_about);
        menu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                switch (item.getItemId()) {
                    case 1:
                        startActivity(new Intent(MainActivity.this, ScanActivity.class));
                        return true;
                    case 2:
                        startActivity(new Intent(MainActivity.this, DevicePickerActivity.class));
                        return true;
                    case 3:
                        showCompatible();
                        return true;
                    case 4:
                        showAbout();
                        return true;
                    default:
                        return false;
                }
            }
        });
        menu.show();
    }

    /** I profili trovati dall'ultima ricerca automatica. */
    private List<Device> compatibleDevices() {
        List<Device> out = new ArrayList<>();
        for (String id : Prefs.compatible(this)) {
            Device d = db.byId(id);
            if (d != null) {
                out.add(d);
            }
        }
        return out;
    }

    private void showCompatible() {
        final List<Device> devices = compatibleDevices();
        CharSequence[] labels = new CharSequence[devices.size()];
        int checked = -1;
        for (int i = 0; i < devices.size(); i++) {
            Device d = devices.get(i);
            labels[i] = getString(R.string.profile_row, d.title(), d.keyCount());
            if (d == device) {
                checked = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_compatible)
                .setSingleChoiceItems(labels, checked, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        Prefs.select(MainActivity.this, devices.get(which));
                        dialog.dismiss();
                        refresh();
                    }
                })
                .setNegativeButton(R.string.close, null)
                .show();
    }

    private void showAbout() {
        int count = db == null ? 0 : db.devices.size();
        String text = getString(R.string.about_text, count,
                getString(sender.hasEmitter() ? R.string.ir_present : R.string.ir_absent));
        new AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setMessage(text)
                .setPositiveButton(R.string.close, null)
                .show();
    }
}
