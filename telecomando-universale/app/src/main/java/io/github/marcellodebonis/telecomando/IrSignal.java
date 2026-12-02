package io.github.marcellodebonis.telecomando;

import java.util.Locale;

/** Un tasto di un telecomando: comando di un protocollo noto oppure segnale grezzo. */
public final class IrSignal {

    /** Nome canonico del tasto (POWER, VOL_UP, ...) oppure stringa vuota. */
    public final String key;
    public final String label;
    /** null per i segnali grezzi. */
    public final String protocol;
    public final int address;
    public final int command;
    public final int frequency;
    /** Durate in microsecondi separate da spazio (solo segnali grezzi). */
    public final String raw;

    private IrSignal(String key, String label, String protocol, int address, int command,
                     int frequency, String raw) {
        this.key = key;
        this.label = label;
        this.protocol = protocol;
        this.address = address;
        this.command = command;
        this.frequency = frequency;
        this.raw = raw;
    }

    public static IrSignal parsed(String key, String label, String protocol, int address,
                                  int command) {
        return new IrSignal(key, label, protocol, address, command, 0, null);
    }

    public static IrSignal raw(String key, String label, int frequency, String data) {
        return new IrSignal(key, label, null, 0, 0, frequency, data);
    }

    public boolean isPower() {
        return key.equals("POWER") || key.equals("+POWER");
    }

    /** Identifica il segnale: due tasti con la stessa firma inviano lo stesso codice. */
    public String signature() {
        if (protocol == null) {
            return "R:" + frequency + ":" + raw;
        }
        return protocol + ":" + Integer.toHexString(address) + ":" + Integer.toHexString(command);
    }

    /** Protocollo + indirizzo: i telecomandi della stessa famiglia lo condividono. */
    public String family() {
        return protocol == null ? null : protocol + ":" + Integer.toHexString(address);
    }

    public String displayLabel() {
        return label.replace('_', ' ').trim();
    }

    public String describe() {
        if (protocol == null) {
            return String.format(Locale.ROOT, "segnale registrato, %d kHz", frequency / 1000);
        }
        return String.format(Locale.ROOT, "%s %02X/%02X", protocol, address, command);
    }

    /** Restituisce null se il segnale non e' trasmissibile. */
    public IrEncoder.Frame frame(boolean toggle) {
        if (protocol != null) {
            return IrEncoder.encode(protocol, address, command, toggle);
        }
        String[] parts = raw.split(" ");
        int[] pattern = new int[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) {
                pattern[i] = Integer.parseInt(parts[i]);
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return new IrEncoder.Frame(frequency, pattern);
    }
}
