package io.github.marcellodebonis.telecomando;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Avvia le schermate vere con un emettitore finto e controlla cosa viene
 * trasmesso. Salva anche un'immagine di ogni schermata in build/screenshots.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w393dp-h851dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class UiTest {

    private static final class FakeTransmitter implements IrSender.Transmitter {
        volatile boolean emitter = true;
        final BlockingQueue<int[]> sent = new LinkedBlockingQueue<>();

        @Override
        public boolean hasEmitter() {
            return emitter;
        }

        @Override
        public void transmit(int frequency, int[] pattern) {
            sent.add(pattern);
        }

        int[] next() throws InterruptedException {
            int[] pattern = sent.poll(5, TimeUnit.SECONDS);
            assertNotNull("nessun segnale trasmesso", pattern);
            return pattern;
        }
    }

    private final FakeTransmitter ir = new FakeTransmitter();
    private Context context;
    private IrDatabase db;

    @Before
    public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        IrSender.testTransmitter = ir;
        final IrDatabase[] holder = new IrDatabase[1];
        Db.load(context, new Db.Callback() {
            @Override
            public void onReady(IrDatabase database) {
                holder[0] = database;
            }
        });
        waitFor(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return holder[0] != null;
            }
        });
        db = holder[0];
    }

    @After
    public void tearDown() {
        IrSender.testTransmitter = null;
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void waitFor(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 20000;
        while (true) {
            idle();
            if (condition.call()) {
                return;
            }
            assertTrue("condizione non raggiunta", System.currentTimeMillis() < deadline);
            Thread.sleep(20);
        }
    }

    private static void screenshot(Activity activity, String name) throws Exception {
        idle();
        View root = activity.getWindow().getDecorView();
        Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(),
                Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        File dir = new File(System.getProperty("screenshots.dir", "build/screenshots"));
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static View keyView(View root, String tag) {
        View view = root.findViewWithTag(tag);
        assertNotNull("tasto " + tag, view);
        return view;
    }

    /** Un TV con tutti i tasti principali tranne HOME. */
    private Device fullTv() {
        Device best = null;
        for (Device d : db.devices) {
            if (d.category.equals("TV") && d.get("POWER") != null && d.get("VOL_UP") != null
                    && d.get("D1") != null && d.get("OK") != null && d.get("HOME") == null
                    && (best == null || d.keyCount() > best.keyCount())) {
                best = d;
            }
        }
        assertNotNull(best);
        return best;
    }

    @Test
    public void mainShowsSetupThenTheSelectedRemote() throws Exception {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        idle();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.emptyState).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.remote).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.noIrBanner).getVisibility());
        screenshot(activity, "1-primo-avvio");

        Device tv = fullTv();
        Prefs.select(context, tv);
        controller.pause().resume();
        idle();
        assertEquals(View.GONE, activity.findViewById(R.id.emptyState).getVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.remote).getVisibility());
        assertEquals(tv.title(),
                ((TextView) activity.findViewById(R.id.deviceTitle)).getText().toString());
        View remote = activity.findViewById(R.id.remote);
        assertTrue(keyView(remote, "POWER").isEnabled());
        assertTrue(keyView(remote, "D1").isEnabled());
        assertFalse("tasto assente nel telecomando", keyView(remote, "HOME").isEnabled());
        screenshot(activity, "2-telecomando");

        keyView(remote, "POWER").performClick();
        assertArrayEquals(tv.get("POWER").frame(false).pattern, ir.next());
        keyView(remote, "VOL_UP").performClick();
        assertArrayEquals(tv.get("VOL_UP").frame(true).pattern, ir.next());
        keyView(remote, "HOME").performClick();
        assertNull("un tasto disabilitato non trasmette", ir.sent.poll(300, TimeUnit.MILLISECONDS));
    }

    @Test
    public void holdingVolumeRepeatsUntilRelease() throws Exception {
        Device tv = fullTv();
        Prefs.select(context, tv);
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        idle();
        View volUp = keyView(activity.findViewById(R.id.remote), "VOL_UP");
        long start = SystemClock.uptimeMillis();
        volUp.performLongClick();
        // Si esegue un'operazione alla volta: finche' il tasto resta premuto la
        // ripetizione non finisce mai, quindi idle() non tornerebbe.
        int sent = runTasksUntilSent(3);
        long elapsed = SystemClock.uptimeMillis() - start;
        assertEquals(3, sent);
        assertTrue("ripetizione ogni 230 ms, trascorsi " + elapsed, elapsed >= 460 && elapsed < 690);

        // il rilascio ferma la ripetizione
        long now = SystemClock.uptimeMillis();
        volUp.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2000));
        assertNull(ir.sent.poll(300, TimeUnit.MILLISECONDS));
    }

    /** Esegue le operazioni in coda una per volta finche' sono stati trasmessi n segnali. */
    private int runTasksUntilSent(int n) throws InterruptedException {
        int sent = 0;
        // il simulatore esegue un fotogramma (1 ms) per operazione
        for (int i = 0; i < 2000 && sent < n; i++) {
            shadowOf(Looper.getMainLooper()).runOneTask();
            Thread.sleep(1); // lascia al thread di invio il tempo di trasmettere
            while (ir.sent.poll() != null) {
                sent++;
            }
        }
        return sent;
    }

    @Test
    public void missingEmitterIsReported() {
        ir.emitter = false;
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        idle();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.noIrBanner).getVisibility());
    }

    @Test
    public void scanStepsThroughCodesAndSelectsAProfile() throws Exception {
        final ScanActivity activity = Robolectric.buildActivity(ScanActivity.class).setup().get();
        final Button start = activity.findViewById(R.id.btnStart);
        waitFor(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return start.isEnabled();
            }
        });
        List<IrDatabase.ScanCode> codes = db.powerCodes(
                Arrays.asList("TV", "Monitor", "Telecomandi universali TV"));
        Button next = activity.findViewById(R.id.btnNext);
        Button prev = activity.findViewById(R.id.btnPrev);
        Button use = activity.findViewById(R.id.btnUse);
        Button reacted = activity.findViewById(R.id.btnReacted);
        assertFalse(use.isEnabled());
        assertFalse(reacted.isEnabled());
        screenshot(activity, "3-ricerca-pronta");

        // modalita' automatica: un codice ogni 1,3 secondi, nell'ordine dell'elenco
        start.performClick();
        idle();
        assertTrue(reacted.isEnabled());
        assertEquals(codes.get(0).signal.signature(), signatureOf(codes, ir.next()));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1300));
        assertEquals(codes.get(1).signal.signature(), signatureOf(codes, ir.next()));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1300));
        assertEquals(codes.get(2).signal.signature(), signatureOf(codes, ir.next()));
        screenshot(activity, "4-ricerca-in-corso");

        // "Ha reagito!" ferma la ricerca sul codice corrente
        reacted.performClick();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3000));
        assertNull(ir.sent.poll(300, TimeUnit.MILLISECONDS));
        assertTrue(use.isEnabled());
        assertEquals(context.getString(R.string.scan_counter, 3, codes.size()),
                ((TextView) activity.findViewById(R.id.scanCounter)).getText().toString());

        // passi manuali avanti e indietro
        prev.performClick();
        assertEquals(codes.get(1).signal.signature(), signatureOf(codes, ir.next()));
        next.performClick();
        assertEquals(codes.get(2).signal.signature(), signatureOf(codes, ir.next()));
        activity.findViewById(R.id.btnResend).performClick();
        assertEquals(codes.get(2).signal.signature(), signatureOf(codes, ir.next()));
        screenshot(activity, "5-ricerca-in-pausa");

        use.performClick();
        idle();
        List<Device> profiles = db.compatible(codes.get(2));
        if (profiles.size() > 1) {
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            shadowOf(dialog).clickOnItem(0);
            idle();
        }
        assertEquals(profiles.get(0).id(), Prefs.current(context));
        assertEquals(profiles.get(0).id(), Prefs.compatible(context).get(0));
        assertTrue(activity.isFinishing());
    }

    private static String signatureOf(List<IrDatabase.ScanCode> codes, int[] pattern) {
        for (IrDatabase.ScanCode code : codes) {
            for (int toggle = 0; toggle < 2; toggle++) {
                if (Arrays.equals(code.signal.frame(toggle == 1).pattern, pattern)) {
                    return code.signal.signature();
                }
            }
        }
        return "sconosciuto";
    }

    @Test
    public void pickerBrowsesSearchesAndSelects() throws Exception {
        DevicePickerActivity activity =
                Robolectric.buildActivity(DevicePickerActivity.class).setup().get();
        idle();
        ListView list = activity.findViewById(R.id.list);
        assertTrue(list.getAdapter().getCount() > db.categories().size());
        screenshot(activity, "6-elenco");

        ((EditText) activity.findViewById(R.id.search)).setText("samsung tv");
        idle();
        List<Device> expected = db.search("samsung tv", 300);
        // risultati + riga finale "Non trovi il tuo modello?"
        assertEquals(expected.size() + 1, list.getAdapter().getCount());
        screenshot(activity, "7-ricerca-per-nome");

        list.performItemClick(null, 0, 0);
        assertEquals(expected.get(0).id(), Prefs.current(context));
        assertEquals(expected.get(0).id(), Prefs.saved(context).get(0));
        assertTrue(activity.isFinishing());
    }

    @Test
    public void everyRemoteKeyHasADistinctCommandTag() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        java.util.Set<String> tags = new java.util.HashSet<>();
        collectTags((ViewGroup) activity.findViewById(R.id.remote), tags);
        assertEquals(27, tags.size());
        assertTrue(tags.containsAll(Arrays.asList("POWER", "INPUT", "MUTE", "VOL_UP", "VOL_DOWN",
                "CH_UP", "CH_DOWN", "UP", "DOWN", "LEFT", "RIGHT", "OK", "BACK", "HOME", "MENU",
                "EXIT", "INFO", "D0", "D9")));
    }

    private static void collectTags(ViewGroup group, java.util.Set<String> tags) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getTag() instanceof String) {
                assertTrue("tag duplicato " + child.getTag(), tags.add((String) child.getTag()));
            } else if (child instanceof ViewGroup) {
                collectTags((ViewGroup) child, tags);
            }
        }
    }
}
