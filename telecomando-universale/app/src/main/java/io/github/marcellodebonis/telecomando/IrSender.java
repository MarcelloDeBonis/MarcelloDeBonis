package io.github.marcellodebonis.telecomando;

import android.content.Context;
import android.hardware.ConsumerIrManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import java.util.concurrent.atomic.AtomicInteger;

/** Invia i segnali con l'emettitore a infrarossi del telefono, fuori dal thread principale. */
final class IrSender {

    interface Listener {
        /** Chiamata sul thread principale quando una trasmissione fallisce. */
        void onSendFailed();
    }

    /** L'emettitore fisico; i test lo sostituiscono con uno finto. */
    interface Transmitter {
        boolean hasEmitter();

        void transmit(int frequency, int[] pattern);
    }

    /** Se impostato (solo nei test) sostituisce l'emettitore del telefono. */
    static Transmitter testTransmitter;

    private final Transmitter transmitter;
    private final HandlerThread thread = new HandlerThread("ir-sender");
    private final Handler worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicInteger pending = new AtomicInteger();
    private final Listener listener;
    /** Bit "toggle" di RC5/RC6: cambia a ogni pressione. Usato solo dal thread worker. */
    private boolean toggle;

    IrSender(Context context, Listener listener) {
        this.transmitter = testTransmitter != null ? testTransmitter : phoneEmitter(context);
        this.listener = listener;
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    private static Transmitter phoneEmitter(Context context) {
        final ConsumerIrManager manager = (ConsumerIrManager) context.getApplicationContext()
                .getSystemService(Context.CONSUMER_IR_SERVICE);
        return new Transmitter() {
            @Override
            public boolean hasEmitter() {
                try {
                    return manager != null && manager.hasIrEmitter();
                } catch (RuntimeException e) {
                    return false;
                }
            }

            @Override
            public void transmit(int frequency, int[] pattern) {
                if (manager == null) {
                    throw new IllegalStateException("nessun emettitore a infrarossi");
                }
                manager.transmit(frequency, pattern);
            }
        };
    }

    boolean hasEmitter() {
        return transmitter.hasEmitter();
    }

    /** Accoda il segnale; se la coda e' gia' piena la pressione viene scartata. */
    void send(final IrSignal signal) {
        if (signal == null || pending.get() >= 3) {
            return;
        }
        pending.incrementAndGet();
        worker.post(new Runnable() {
            @Override
            public void run() {
                try {
                    IrEncoder.Frame frame = signal.frame(toggle);
                    toggle = !toggle;
                    if (frame == null) {
                        throw new IllegalArgumentException("segnale non trasmissibile");
                    }
                    transmitter.transmit(frame.frequency, frame.pattern);
                } catch (RuntimeException e) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            listener.onSendFailed();
                        }
                    });
                } finally {
                    pending.decrementAndGet();
                }
            }
        });
    }

    void release() {
        thread.quitSafely();
    }
}
