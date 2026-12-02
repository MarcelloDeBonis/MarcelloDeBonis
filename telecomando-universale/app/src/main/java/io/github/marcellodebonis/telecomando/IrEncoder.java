package io.github.marcellodebonis.telecomando;

/**
 * Converte un comando (protocollo, indirizzo, comando) nella sequenza di
 * impulsi da passare a ConsumerIrManager: durate in microsecondi, alternando
 * acceso/spento e partendo da acceso.
 *
 * I campi indirizzo/comando seguono la stessa convenzione dei file ".ir" del
 * Flipper Zero, da cui proviene il database dei codici.
 */
public final class IrEncoder {

    public static final class Frame {
        public final int frequency;
        public final int[] pattern;

        Frame(int frequency, int[] pattern) {
            this.frequency = frequency;
            this.pattern = pattern;
        }
    }

    private IrEncoder() {
    }

    /** Restituisce null se il protocollo non e' supportato. */
    public static Frame encode(String protocol, int address, int command, boolean toggle) {
        long a = address & 0xFFFFFFFFL;
        long c = command & 0xFFFFFFFFL;
        switch (protocol) {
            case "NEC":
                return new Frame(38000, nec((a & 0xFF) | ((~a & 0xFF) << 8)
                        | ((c & 0xFF) << 16) | ((~c & 0xFF) << 24), 32));
            case "NECext":
                return new Frame(38000, nec((a & 0xFFFF) | ((c & 0xFFFF) << 16), 32));
            case "NEC42":
                return new Frame(38000, nec((a & 0x1FFF) | ((~a & 0x1FFF) << 13)
                        | ((c & 0xFF) << 26) | ((~c & 0xFF) << 34), 42));
            case "NEC42ext":
                return new Frame(38000, nec((a & 0x3FFFFFF) | ((c & 0xFFFF) << 26), 42));
            case "Samsung32":
                return new Frame(38000, pulseDistance(4500, 4500, 550, 1650, 550,
                        (a & 0xFF) | ((a & 0xFF) << 8) | ((c & 0xFF) << 16) | ((~c & 0xFF) << 24),
                        32, 46000));
            case "Kaseikyo":
                return new Frame(38000, pulseDistance(3456, 1728, 432, 1296, 432,
                        kaseikyo(a, c), 48, 75000));
            case "RCA":
                return new Frame(38000, pulseDistance(4000, 4000, 500, 2000, 1000,
                        (a & 0xF) | ((c & 0xFF) << 4) | ((~a & 0xF) << 12) | ((~c & 0xFF) << 16),
                        24, 8000));
            case "Pioneer":
                return new Frame(40000, repeat(pulseDistance(8500, 4225, 500, 1500, 500,
                        (a & 0xFF) | ((~a & 0xFF) << 8) | ((c & 0xFF) << 16) | ((~c & 0xFF) << 24),
                        32, 26000), 2));
            case "SIRC":
                return new Frame(40000, sirc((c & 0x7F) | ((a & 0x1F) << 7), 12));
            case "SIRC15":
                return new Frame(40000, sirc((c & 0x7F) | ((a & 0xFF) << 7), 15));
            case "SIRC20":
                return new Frame(40000, sirc((c & 0x7F) | ((a & 0x1FFF) << 7), 20));
            case "RC5":
                return new Frame(36000, rc5(address, command, toggle, true));
            case "RC5X":
                return new Frame(36000, rc5(address, command, toggle, false));
            case "RC6":
                return new Frame(36000, rc6(address, command, toggle));
            default:
                return null;
        }
    }

    private static int[] nec(long data, int bits) {
        return pulseDistance(9000, 4500, 560, 1690, 560, data, bits, 40000);
    }

    /** Codifica a distanza d'impulso, bit meno significativo per primo. */
    private static int[] pulseDistance(int headerMark, int headerSpace, int mark, int oneSpace,
                                       int zeroSpace, long data, int bits, int gap) {
        int[] p = new int[2 + bits * 2 + 2];
        int i = 0;
        p[i++] = headerMark;
        p[i++] = headerSpace;
        for (int b = 0; b < bits; b++) {
            p[i++] = mark;
            p[i++] = ((data >> b) & 1) != 0 ? oneSpace : zeroSpace;
        }
        p[i++] = mark;
        p[i] = gap;
        return p;
    }

    private static long kaseikyo(long address, long command) {
        long id = (address >> 24) & 0x3;
        long vendor = (address >> 8) & 0xFFFF;
        long genre1 = (address >> 4) & 0xF;
        long genre2 = address & 0xF;
        long d0 = vendor & 0xFF;
        long d1 = vendor >> 8;
        long parity = d0 ^ d1;
        parity = (parity & 0xF) ^ (parity >> 4);
        long d2 = (parity & 0xF) | (genre1 << 4);
        long d3 = genre2 | ((command & 0xF) << 4);
        long d4 = ((id << 6) | (command >> 4)) & 0xFF;
        long d5 = d2 ^ d3 ^ d4;
        return d0 | (d1 << 8) | (d2 << 16) | (d3 << 24) | (d4 << 32) | (d5 << 40);
    }

    /** Sony: larghezza d'impulso, trama ripetuta tre volte ogni 45 ms. */
    private static int[] sirc(long data, int bits) {
        int[] one = new int[2 + bits * 2];
        int i = 0;
        int total = 3000;
        one[i++] = 2400;
        one[i++] = 600;
        for (int b = 0; b < bits; b++) {
            int mark = ((data >> b) & 1) != 0 ? 1200 : 600;
            one[i++] = mark;
            one[i++] = 600;
            total += mark + 600;
        }
        // L'ultimo spazio diventa la pausa fino alla trama successiva.
        one[one.length - 1] = 45000 - (total - 600);
        return repeat(one, 3);
    }

    private static int[] repeat(int[] frame, int times) {
        int[] p = new int[frame.length * times];
        for (int t = 0; t < times; t++) {
            System.arraycopy(frame, 0, p, t * frame.length, frame.length);
        }
        return p;
    }

    /** Philips RC5: Manchester, 889 us per mezzo bit, "1" = spento poi acceso. */
    private static int[] rc5(int address, int command, boolean toggle, boolean secondStartBit) {
        Builder b = new Builder();
        manchester(b, true, 889, false);
        manchester(b, secondStartBit, 889, false);
        manchester(b, toggle, 889, false);
        for (int i = 4; i >= 0; i--) {
            manchester(b, ((address >> i) & 1) != 0, 889, false);
        }
        for (int i = 5; i >= 0; i--) {
            manchester(b, ((command >> i) & 1) != 0, 889, false);
        }
        return b.finish(90000);
    }

    /** Philips RC6 modo 0: Manchester, 444 us per mezzo bit, "1" = acceso poi spento. */
    private static int[] rc6(int address, int command, boolean toggle) {
        Builder b = new Builder();
        b.add(true, 2666);
        b.add(false, 889);
        manchester(b, true, 444, true);
        for (int i = 0; i < 3; i++) {
            manchester(b, false, 444, true);
        }
        manchester(b, toggle, 889, true);
        for (int i = 7; i >= 0; i--) {
            manchester(b, ((address >> i) & 1) != 0, 444, true);
        }
        for (int i = 7; i >= 0; i--) {
            manchester(b, ((command >> i) & 1) != 0, 444, true);
        }
        return b.finish(83000);
    }

    private static void manchester(Builder b, boolean bit, int half, boolean oneIsMarkFirst) {
        boolean markFirst = bit == oneIsMarkFirst;
        b.add(markFirst, half);
        b.add(!markFirst, half);
    }

    /** Accumula livelli acceso/spento unendo quelli consecutivi uguali. */
    private static final class Builder {
        private int[] buf = new int[96];
        private int n;
        private boolean lastMark;

        void add(boolean mark, int duration) {
            if (n == 0 && !mark) {
                return; // la sequenza deve iniziare con un impulso acceso
            }
            if (n > 0 && lastMark == mark) {
                buf[n - 1] += duration;
                return;
            }
            if (n == buf.length) {
                buf = java.util.Arrays.copyOf(buf, n * 2);
            }
            buf[n++] = duration;
            lastMark = mark;
        }

        int[] finish(int gap) {
            add(false, gap);
            return java.util.Arrays.copyOf(buf, n);
        }
    }
}
