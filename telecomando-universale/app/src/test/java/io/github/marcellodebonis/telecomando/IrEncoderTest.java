package io.github.marcellodebonis.telecomando;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class IrEncoderTest {

    /** Decodifica una trama a distanza d'impulso in byte (bit meno significativo per primo). */
    private static int[] pulseDistanceBytes(int[] p, int bits, int oneSpaceMin) {
        int[] bytes = new int[(bits + 7) / 8];
        for (int b = 0; b < bits; b++) {
            if (p[3 + b * 2] > oneSpaceMin) {
                bytes[b / 8] |= 1 << (b % 8);
            }
        }
        return bytes;
    }

    /** Espande una trama Manchester in mezzi bit (true = acceso). */
    private static String halves(int[] p, int from, int half, int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < p.length && sb.length() < count; i++) {
            int n = Math.round(p[i] / (float) half);
            for (int k = 0; k < n && sb.length() < count; k++) {
                sb.append((i - from) % 2 == 0 ? '1' : '0');
            }
        }
        return sb.toString();
    }

    @Test
    public void necSendsAddressCommandAndInverses() {
        IrEncoder.Frame f = IrEncoder.encode("NEC", 0x04, 0x08, false);
        assertEquals(38000, f.frequency);
        assertEquals(9000, f.pattern[0]);
        assertEquals(4500, f.pattern[1]);
        assertEquals(2 + 64 + 2, f.pattern.length);
        assertArrayEquals(new int[]{0x04, 0xFB, 0x08, 0xF7}, pulseDistanceBytes(f.pattern, 32, 1000));
    }

    @Test
    public void necExtSendsSixteenBitFields() {
        IrEncoder.Frame f = IrEncoder.encode("NECext", 0x7D02, 0xB946, false);
        assertArrayEquals(new int[]{0x02, 0x7D, 0x46, 0xB9}, pulseDistanceBytes(f.pattern, 32, 1000));
    }

    @Test
    public void nec42SendsThirteenBitAddressAndInverse() {
        IrEncoder.Frame f = IrEncoder.encode("NEC42", 0x1234 & 0x1FFF, 0x5A, false);
        assertEquals(2 + 84 + 2, f.pattern.length);
        long data = 0;
        for (int b = 0; b < 42; b++) {
            if (f.pattern[3 + b * 2] > 1000) {
                data |= 1L << b;
            }
        }
        assertEquals(0x1234, data & 0x1FFF);
        assertEquals(~0x1234 & 0x1FFF, (data >> 13) & 0x1FFF);
        assertEquals(0x5A, (data >> 26) & 0xFF);
        assertEquals(~0x5A & 0xFF, (data >> 34) & 0xFF);
    }

    @Test
    public void samsungPowerMatchesKnownCode() {
        // Il codice di accensione dei TV Samsung e' noto come E0E040BF (MSB per primo).
        IrEncoder.Frame f = IrEncoder.encode("Samsung32", 0x07, 0x02, false);
        assertEquals(4500, f.pattern[0]);
        assertEquals(4500, f.pattern[1]);
        assertArrayEquals(new int[]{0x07, 0x07, 0x02, 0xFD}, pulseDistanceBytes(f.pattern, 32, 1000));
    }

    @Test
    public void sonyPowerMatchesKnownCode() {
        // Accensione dei TV Sony: 0xA90 su 12 bit, trama ripetuta tre volte ogni 45 ms.
        IrEncoder.Frame f = IrEncoder.encode("SIRC", 0x01, 0x15, false);
        assertEquals(40000, f.frequency);
        int frameLength = 2 + 24;
        assertEquals(frameLength * 3, f.pattern.length);
        int value = 0;
        int duration = 0;
        for (int b = 0; b < 12; b++) {
            value = (value << 1) | (f.pattern[2 + b * 2] > 900 ? 1 : 0);
        }
        for (int i = 0; i < frameLength; i++) {
            duration += f.pattern[i];
        }
        assertEquals(0xA90, value);
        assertEquals(45000, duration);
        assertEquals(2400, f.pattern[frameLength]);
    }

    @Test
    public void kaseikyoPowerMatchesPanasonicFrame() {
        // Accensione dei TV Panasonic: 40 04 01 00 BC BD (MSB per primo),
        // cioe' 02 20 80 00 3D BD leggendo il bit meno significativo per primo.
        IrEncoder.Frame f = IrEncoder.encode("Kaseikyo", 0x00200280, 0x3D0, false);
        assertEquals(3456, f.pattern[0]);
        assertEquals(1728, f.pattern[1]);
        assertArrayEquals(new int[]{0x02, 0x20, 0x80, 0x00, 0x3D, 0xBD},
                pulseDistanceBytes(f.pattern, 48, 800));
    }

    @Test
    public void rcaSendsFieldsThenInverses() {
        IrEncoder.Frame f = IrEncoder.encode("RCA", 0xF, 0x54, false);
        assertEquals(4000, f.pattern[0]);
        int[] bytes = pulseDistanceBytes(f.pattern, 24, 1500);
        int data = bytes[0] | (bytes[1] << 8) | (bytes[2] << 16);
        assertEquals(0xF, data & 0xF);
        assertEquals(0x54, (data >> 4) & 0xFF);
        assertEquals(0x0, (data >> 12) & 0xF);
        assertEquals(0xAB, (data >> 16) & 0xFF);
    }

    @Test
    public void pioneerSendsFrameTwice() {
        IrEncoder.Frame f = IrEncoder.encode("Pioneer", 0xAA, 0x1C, false);
        assertEquals(40000, f.frequency);
        assertEquals((2 + 64 + 2) * 2, f.pattern.length);
        assertArrayEquals(new int[]{0xAA, 0x55, 0x1C, 0xE3}, pulseDistanceBytes(f.pattern, 32, 1000));
        assertEquals(8500, f.pattern[68]);
    }

    @Test
    public void rc5EncodesStartToggleAddressCommand() {
        // Il primo mezzo bit (spento) del primo start bit non si trasmette.
        IrEncoder.Frame f = IrEncoder.encode("RC5", 0, 12, false);
        assertEquals(36000, f.frequency);
        assertEquals("0" + "1" + "01" + "10" + "1010101010" + "101001011010",
                "0" + halves(f.pattern, 0, 889, 27));
        IrEncoder.Frame toggled = IrEncoder.encode("RC5", 0, 12, true);
        assertEquals("1" + "01" + "01" + "1010101010" + "101001011010",
                halves(toggled.pattern, 0, 889, 27));
    }

    @Test
    public void rc5xClearsSecondStartBit() {
        IrEncoder.Frame f = IrEncoder.encode("RC5X", 5, 1, false);
        // start 1, secondo start 0, toggle 0, indirizzo 00101, comando 000001
        assertEquals("1" + "10" + "10" + "1010011001" + "101010101001",
                halves(f.pattern, 0, 889, 27));
    }

    @Test
    public void rc6EncodesLeaderModeToggleAddressCommand() {
        IrEncoder.Frame f = IrEncoder.encode("RC6", 0, 12, true);
        assertEquals(36000, f.frequency);
        assertEquals(2666, f.pattern[0]);
        // dopo l'impulso iniziale: pausa 889 (2 mezzi bit), start 1, modo 000,
        // toggle 1 a durata doppia, indirizzo 00000000, comando 00001100
        String expected = "00" + "10" + "010101" + "1100"
                + "0101010101010101" + "0101010110100101";
        assertEquals(expected, halves(f.pattern, 1, 444, expected.length()).replace('1', 'x')
                .replace('0', '1').replace('x', '0'));
    }

    @Test
    public void everyFrameEndsWithAGap() {
        String[] protocols = {"NEC", "NECext", "NEC42", "NEC42ext", "Samsung32", "Kaseikyo", "RCA",
                "Pioneer", "SIRC", "SIRC15", "SIRC20", "RC5", "RC5X", "RC6"};
        for (String protocol : protocols) {
            for (int toggle = 0; toggle < 2; toggle++) {
                IrEncoder.Frame f = IrEncoder.encode(protocol, 0x15, 0x2A, toggle == 1);
                assertNotNull(protocol, f);
                assertEquals(protocol + " deve finire con una pausa", 0, f.pattern.length % 2);
                for (int d : f.pattern) {
                    assertEquals(protocol, true, d > 0);
                }
            }
        }
    }

    @Test
    public void unknownProtocolIsRejected() {
        assertNull(IrEncoder.encode("Sconosciuto", 1, 2, false));
    }

    @Test
    public void rawSignalIsParsed() {
        IrEncoder.Frame f = IrSignal.raw("", "x", 38000, "9000 4500 560 560").frame(false);
        assertEquals(38000, f.frequency);
        assertArrayEquals(new int[]{9000, 4500, 560, 560}, f.pattern);
    }
}
