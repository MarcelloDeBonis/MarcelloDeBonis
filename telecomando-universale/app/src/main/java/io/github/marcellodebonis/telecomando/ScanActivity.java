package io.github.marcellodebonis.telecomando;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Ricerca automatica: prova uno alla volta i codici di accensione conosciuti
 * finche' il dispositivo reagisce, poi propone i telecomandi compatibili.
 */
public class ScanActivity extends Activity implements IrSender.Listener {

    private static final long INTERVAL_MS = 1300;
    private static final int MAX_PROFILES = 80;

    /** Categorie del database per ogni voce di R.array.scan_groups (null = tutte). */
    private static final String[][] GROUPS = {
            {"TV", "Monitor", "Telecomandi universali TV"},
            {"Proiettori"},
            {"Decoder", "Streaming"},
            {"Soundbar", "Casse", "Amplificatori AV"},
            {"DVD e Blu-ray"},
            null,
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private IrSender sender;
    private IrDatabase db;
    private List<IrDatabase.ScanCode> codes = Collections.emptyList();
    /** Indice dell'ultimo codice inviato, -1 se la ricerca non e' ancora partita. */
    private int index = -1;
    private boolean running;
    private boolean failureShown;

    private TextView counter;
    private TextView codeText;
    private TextView brandsText;
    private TextView hint;
    private ProgressBar progress;
    private Button btnStart;
    private Button btnPrev;
    private Button btnNext;
    private Button btnResend;
    private Button btnReacted;
    private Button btnUse;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            if (index + 1 >= codes.size()) {
                running = false;
                update();
                return;
            }
            index++;
            sendCurrent();
            update();
            handler.postDelayed(this, INTERVAL_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scan);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        sender = new IrSender(this, this);

        counter = findViewById(R.id.scanCounter);
        codeText = findViewById(R.id.scanCode);
        brandsText = findViewById(R.id.scanBrands);
        hint = findViewById(R.id.scanHint);
        progress = findViewById(R.id.scanProgress);
        btnStart = findViewById(R.id.btnStart);
        btnPrev = findViewById(R.id.btnPrev);
        btnNext = findViewById(R.id.btnNext);
        btnResend = findViewById(R.id.btnResend);
        btnReacted = findViewById(R.id.btnReacted);
        btnUse = findViewById(R.id.btnUse);

        findViewById(R.id.noIrBanner).setVisibility(sender.hasEmitter() ? View.GONE : View.VISIBLE);
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        Spinner groups = findViewById(R.id.scanGroup);
        ArrayAdapter<CharSequence> groupAdapter = ArrayAdapter.createFromResource(this,
                R.array.scan_groups, R.layout.row_simple);
        groups.setAdapter(groupAdapter);
        groups.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                loadCodes(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (running) {
                    pause();
                } else {
                    if (index + 1 >= codes.size()) {
                        index = -1; // arrivati in fondo: si riparte dall'inizio
                    }
                    running = true;
                    handler.post(tick);
                }
                update();
            }
        });
        btnReacted.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pause();
                update();
            }
        });
        btnPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                step(-1);
            }
        });
        btnNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                step(1);
            }
        });
        btnResend.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendCurrent();
            }
        });
        btnUse.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseProfile();
            }
        });

        Db.load(this, new Db.Callback() {
            @Override
            public void onReady(IrDatabase database) {
                db = database;
                if (!isFinishing()) {
                    loadCodes(((Spinner) findViewById(R.id.scanGroup)).getSelectedItemPosition());
                }
            }
        });
        update();
    }

    @Override
    protected void onPause() {
        pause();
        update();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(tick);
        sender.release();
        super.onDestroy();
    }

    private void loadCodes(int group) {
        pause();
        index = -1;
        if (db != null && group >= 0 && group < GROUPS.length) {
            codes = db.powerCodes(GROUPS[group] == null ? null : Arrays.asList(GROUPS[group]));
        }
        update();
    }

    private void pause() {
        running = false;
        handler.removeCallbacks(tick);
    }

    /** Passa manualmente al codice precedente/successivo e lo invia. */
    private void step(int delta) {
        pause();
        if (codes.isEmpty()) {
            return;
        }
        index = Math.max(0, Math.min(codes.size() - 1, index + delta));
        sendCurrent();
        update();
    }

    private void sendCurrent() {
        if (index >= 0 && index < codes.size()) {
            sender.send(codes.get(index).signal);
        }
    }

    private void update() {
        boolean hasCodes = !codes.isEmpty();
        boolean started = index >= 0;
        progress.setMax(Math.max(1, codes.size()));
        progress.setProgress(index + 1);
        if (db == null) {
            counter.setText(R.string.loading);
        } else if (!started) {
            counter.setText(getResources().getQuantityString(R.plurals.scan_ready,
                    codes.size(), codes.size()));
        } else {
            counter.setText(getString(R.string.scan_counter, index + 1, codes.size()));
        }
        if (started) {
            IrDatabase.ScanCode code = codes.get(index);
            codeText.setText(code.signal.describe());
            brandsText.setText(brandSummary(code));
        } else {
            codeText.setText("");
            brandsText.setText("");
        }
        if (running) {
            hint.setText(R.string.scan_hint_running);
        } else if (started && index + 1 >= codes.size()) {
            hint.setText(R.string.scan_hint_end);
        } else if (started) {
            hint.setText(getString(R.string.scan_hint_paused, index + 1));
        } else {
            hint.setText(R.string.scan_hint_start);
        }
        btnStart.setText(running ? R.string.scan_pause
                : started ? R.string.scan_resume : R.string.scan_start);
        btnStart.setEnabled(hasCodes);
        btnReacted.setEnabled(running);
        btnPrev.setEnabled(started && index > 0);
        btnNext.setEnabled(hasCodes && index + 1 < codes.size());
        btnResend.setEnabled(started);
        btnUse.setEnabled(started && !running);
    }

    /** Le marche che usano il codice, es. "LG, Vizio, Hisense e altre 5". */
    private String brandSummary(IrDatabase.ScanCode code) {
        Set<String> brands = new LinkedHashSet<>();
        for (Device d : code.devices) {
            // nelle raccolte "universali" la marca e' il nome del singolo codice
            brands.add(d.brand.equals("Generico") ? code.signal.displayLabel() : d.brand);
        }
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (String b : brands) {
            if (shown == 4) {
                break;
            }
            if (shown > 0) {
                sb.append(", ");
            }
            sb.append(b);
            shown++;
        }
        int more = brands.size() - shown;
        if (more > 0) {
            sb.append(' ').append(getResources().getQuantityString(R.plurals.and_more, more, more));
        }
        return sb.toString();
    }

    private void chooseProfile() {
        if (index < 0 || index >= codes.size()) {
            return;
        }
        List<Device> all = db.compatible(codes.get(index));
        final List<Device> profiles = new ArrayList<>(
                all.subList(0, Math.min(MAX_PROFILES, all.size())));
        if (profiles.size() == 1) {
            use(profiles.get(0), profiles);
            return;
        }
        CharSequence[] labels = new CharSequence[profiles.size()];
        for (int i = 0; i < labels.length; i++) {
            Device d = profiles.get(i);
            labels[i] = getString(R.string.profile_row, d.title(), d.keyCount());
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.choose_profile)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        use(profiles.get(which), profiles);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void use(Device device, List<Device> profiles) {
        Prefs.select(this, device);
        Prefs.setCompatible(this, profiles);
        Toast.makeText(this, R.string.profile_set, Toast.LENGTH_LONG).show();
        finish();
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
}
