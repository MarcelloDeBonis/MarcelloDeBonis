#!/usr/bin/env python3
"""Genera app/src/main/assets/irdb.txt a partire da un clone di Flipper-IRDB.

Uso:
    git clone --depth 1 https://github.com/Lucaslhm/Flipper-IRDB
    python3 tools/build_irdb.py /percorso/Flipper-IRDB [file_di_uscita] [-v]

Formato del file generato (testo UTF-8, campi separati da TAB):
    @<categoria>\t<marca>\t<modello>        inizio di un dispositivo
    <tasto>\t<etichetta>\tP\t<protocollo>\t<indirizzo hex>\t<comando hex>
    <tasto>\t<etichetta>\tR\t<frequenza>\t<durate in microsecondi separate da spazio>

<tasto> e' il nome canonico (POWER, VOL_UP, ...) oppure vuoto se il tasto
non corrisponde a nessuno di quelli del telecomando principale. "+POWER"
indica un ulteriore codice di accensione usato solo dalla ricerca automatica.
"""
import os
import re
import sys
from collections import Counter

# Cartelle di Flipper-IRDB -> categoria mostrata nell'app.
CATEGORIES = [
    ("TVs", "TV"),
    ("Monitors", "Monitor"),
    ("Universal_TV_Remotes", "Telecomandi universali TV"),
    ("Projectors", "Proiettori"),
    ("DVB-T", "Decoder"),
    ("TV_Tuner", "Decoder"),
    ("Cable_Boxes", "Decoder"),
    ("Converters", "Decoder"),
    ("Streaming_Devices", "Streaming"),
    ("SoundBars", "Soundbar"),
    ("Speakers", "Casse"),
    ("Audio_and_Video_Receivers", "Amplificatori AV"),
    ("DVD_Players", "DVD e Blu-ray"),
    ("Blu-Ray", "DVD e Blu-ray"),
    ("Multimedia", "Multimedia"),
    ("Computers", "Multimedia"),
]

# I file di _Converted_/IR_Plus sono divisi solo per marca: la categoria
# si ricava dal nome del file.
IR_PLUS_RULES = [
    (r"air.?cond|\bac\b|clima", None),  # i climatizzatori inviano stati, non tasti
    (r"camera", None),
    (r"\btv\b|^tv|televis|lcd|led.?tv|plasma", "TV"),
    (r"monitor", "Monitor"),
    (r"proj", "Proiettori"),
    (r"dvb|sat|stb|decoder|cable|receiver.?hd|freesat|freeview|iptv", "Decoder"),
    (r"sound.?bar", "Soundbar"),
    (r"speaker|audio|hifi|hi-fi|amp|stereo", "Casse"),
    (r"dvd|blu.?ray|bd", "DVD e Blu-ray"),
]
IR_PLUS_DEFAULT = "Altri dispositivi"

SUPPORTED = {
    "NEC", "NECext", "NEC42", "NEC42ext", "Samsung32", "RC5", "RC5X", "RC6",
    "SIRC", "SIRC15", "SIRC20", "Kaseikyo", "RCA", "Pioneer",
}

# Nome canonico -> alias (gia' normalizzati), in ordine di preferenza.
ALIASES = {
    "POWER": ["power", "pwr", "power_toggle", "on_off", "on/off", "onoff", "power_on_off",
              "power_on/off", "off/on", "standby", "power_button", "pow", "power_tv",
              "tv_power", "standby/on", "stand_by", "power_standby"],
    "INPUT": ["source", "input", "src", "input_source", "inputs", "tv/av", "av/tv", "av",
              "tv_av", "source_input", "input_select", "sources"],
    "MUTE": ["mute", "mute/unmute", "muting", "vol_mute", "volume_mute", "mute_toggle"],
    "VOL_UP": ["vol_up", "vol+", "volume_up", "volume+", "volup", "vol_plus", "v+",
               "volume_plus", "vol_+", "volume_+", "volumeup"],
    "VOL_DOWN": ["vol_dn", "vol_down", "vol-", "volume_down", "volume-", "voldown", "vol_minus",
                 "v-", "voldn", "volume_minus", "vol__", "volume_dn", "volumedown", "vol_dwn"],
    "CH_UP": ["ch_next", "ch_up", "ch+", "channel_up", "channel+", "chup", "ch_plus", "prog+",
              "p+", "chan_up", "channel_next", "ch_+", "program_up", "prog_up", "pr+", "channelup"],
    "CH_DOWN": ["ch_prev", "ch_down", "ch-", "channel_down", "channel-", "chdown", "ch_minus",
                "prog-", "p-", "chan_down", "channel_prev", "ch_dn", "program_down", "prog_down",
                "pr-", "channeldown", "ch_dwn"],
    "UP": ["up", "arrow_up", "up_arrow", "cursor_up", "nav_up", "dpad_up", "key_up", "menu_up"],
    "DOWN": ["down", "arrow_down", "down_arrow", "cursor_down", "nav_down", "dpad_down",
             "key_down", "menu_down", "dn"],
    "LEFT": ["left", "arrow_left", "left_arrow", "cursor_left", "nav_left", "dpad_left",
             "key_left", "menu_left"],
    "RIGHT": ["right", "arrow_right", "right_arrow", "cursor_right", "nav_right", "dpad_right",
              "key_right", "menu_right"],
    "OK": ["ok", "enter", "select", "ok/enter", "enter/ok", "center", "ok_enter", "confirm",
           "sel", "ok/select", "menu_ok", "ok/menu"],
    "BACK": ["back", "return", "back/exit", "return/back", "back/return", "exit/back", "prev_menu"],
    "EXIT": ["exit", "quit", "esc", "close", "cancel", "exit_menu"],
    "HOME": ["home", "smart_hub", "smart", "smart_tv", "home_menu", "hub"],
    "MENU": ["menu", "settings", "setup", "main_menu", "menu/exit", "options", "tools", "setting"],
    "INFO": ["info", "display", "information", "info/display", "i", "osd", "status"],
}
for d in range(10):
    ALIASES["D%d" % d] = [str(d), "num_%d" % d, "num%d" % d, "digit_%d" % d, "key_%d" % d,
                          "btn_%d" % d, "number_%d" % d, "%d_" % d, "n%d" % d, "ch_%d" % d,
                          "numeric_%d" % d, "button_%d" % d]

ALIAS_RANK = {}
for key, names in ALIASES.items():
    for rank, n in enumerate(names):
        ALIAS_RANK[n] = (key, rank)


def norm(name):
    n = name.strip().lower()
    n = re.sub(r"[\s.]+", "_", n)
    return n.strip("_") if len(n.strip("_")) else n


def clean(text):
    return re.sub(r"[\t\r\n]+", " ", text).strip()


def parse_ir(path):
    """Restituisce [(nome, 'P', proto, addr, cmd) | (nome, 'R', freq, dati)]."""
    signals = []
    cur = {}

    def flush():
        if not cur.get("name") or cur["name"].strip().lower() == "unknown":
            return
        if cur.get("type") == "parsed" and cur.get("protocol") in SUPPORTED:
            try:
                addr = int.from_bytes(bytes.fromhex(cur["address"].replace(" ", "")), "little")
                cmd = int.from_bytes(bytes.fromhex(cur["command"].replace(" ", "")), "little")
            except (KeyError, ValueError):
                return
            signals.append((clean(cur["name"]), "P", cur["protocol"], addr, cmd))
        elif cur.get("type") == "raw":
            try:
                freq = int(float(cur.get("frequency", "38000")))
                data = [int(float(x)) for x in cur["data"].split()]
            except (KeyError, ValueError):
                return
            # ConsumerIrManager accetta al massimo ~2 secondi per trasmissione.
            if 4 <= len(data) <= 1000 and all(0 < d < 400000 for d in data) \
                    and sum(data) < 1900000 and 20000 <= freq <= 60000:
                signals.append((clean(cur["name"]), "R", freq, " ".join(map(str, data))))

    with open(path, encoding="utf-8", errors="replace") as fh:
        for line in fh:
            line = line.strip()
            if line.startswith("#") or not line:
                continue
            if ":" not in line:
                continue
            k, v = line.split(":", 1)
            k, v = k.strip().lower(), v.strip()
            if k == "name":
                flush()
                cur = {"name": v}
            else:
                cur[k] = v
    flush()
    return signals


def assign_keys(signals, power_list=False):
    """Associa ad ogni segnale il tasto canonico (uno solo per tasto)."""
    best = {}
    for idx, sig in enumerate(signals):
        hit = ALIAS_RANK.get(norm(sig[0]))
        if hit and (hit[0] not in best or hit[1] < best[hit[0]][0]):
            best[hit[0]] = (hit[1], idx)
    keys = [""] * len(signals)
    for key, (_, idx) in best.items():
        keys[idx] = key
    # Altri codici di accensione dello stesso file (raccolte "universali"):
    # non hanno un tasto sul telecomando ma servono alla ricerca automatica.
    for idx, sig in enumerate(signals):
        if not keys[idx] and (power_list or ALIAS_RANK.get(norm(sig[0]), ("",))[0] == "POWER"):
            keys[idx] = "POWER" if "POWER" not in best and idx == 0 else "+POWER"
    return keys


def pretty(name):
    return re.sub(r"\s+", " ", name.replace("_", " ")).strip()


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("-")]
    verbose = "-v" in sys.argv
    if not args:
        sys.exit(__doc__)
    src = args[0]
    here = os.path.dirname(os.path.abspath(__file__))
    out_path = os.path.abspath(args[1] if len(args) > 1 else os.path.join(
        here, "..", "app", "src", "main", "assets", "irdb.txt"))

    devices = []  # (categoria, marca, modello, segnali)

    for folder, category in CATEGORIES:
        base = os.path.join(src, folder)
        for root, _, files in sorted(os.walk(base)):
            for f in sorted(files):
                if not f.lower().endswith(".ir"):
                    continue
                rel = os.path.relpath(os.path.join(root, f), base).split(os.sep)
                brand = pretty(rel[0]) if len(rel) > 1 else "Generico"
                model = pretty(" ".join(rel[1:])[:-3] if len(rel) > 1 else f[:-3])
                # Toglie la marca ripetuta all'inizio del modello.
                if model.lower().startswith(brand.lower() + " ") and len(model) > len(brand) + 1:
                    model = model[len(brand) + 1:]
                devices.append((category, brand, model, parse_ir(os.path.join(root, f))))

    base = os.path.join(src, "_Converted_", "IR_Plus")
    for root, _, files in sorted(os.walk(base)):
        for f in sorted(files):
            if not f.lower().endswith(".ir"):
                continue
            rel = os.path.relpath(os.path.join(root, f), base).split(os.sep)
            if len(rel) < 3:
                continue
            category = IR_PLUS_DEFAULT
            for pattern, cat in IR_PLUS_RULES:
                if re.search(pattern, f[:-3].lower()):
                    category = cat
                    break
            if category is None:
                continue
            devices.append((category, pretty(rel[1]), pretty(f[:-3]),
                            parse_ir(os.path.join(root, f))))

    seen = set()
    names = set()
    stats = Counter()
    unmapped = Counter()
    lines = []
    for category, brand, model, signals in devices:
        if not signals:
            stats["vuoti"] += 1
            continue
        fingerprint = (category, brand.lower(), tuple(s[1:] for s in signals))
        if fingerprint in seen:
            stats["duplicati"] += 1
            continue
        seen.add(fingerprint)
        # File che elencano solo codici di spegnimento, uno per marca.
        keys = assign_keys(signals, power_list="power off" in model.lower())
        # L'app identifica un dispositivo con categoria+marca+modello: devono essere unici.
        brand, model = clean(brand), clean(model) or "Telecomando"
        base_model, n = model, 1
        while (category, brand.lower(), model.lower()) in names:
            n += 1
            model = "%s (%d)" % (base_model, n)
        names.add((category, brand.lower(), model.lower()))
        lines.append("@%s\t%s\t%s" % (category, brand, model))
        stats["dispositivi"] += 1
        stats["cat:" + category] += 1
        for key, sig in zip(keys, signals):
            if not key:
                unmapped[norm(sig[0])] += 1
            if sig[1] == "P":
                lines.append("%s\t%s\tP\t%s\t%X\t%X" % (key, sig[0], sig[2], sig[3], sig[4]))
            else:
                lines.append("%s\t%s\tR\t%d\t%s" % (key, sig[0], sig[2], sig[3]))
            stats["segnali"] += 1

    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    with open(out_path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write("\n".join(lines) + "\n")

    for k in sorted(stats):
        print("%-34s %d" % (k, stats[k]))
    print("dimensione: %.1f MB" % (os.path.getsize(out_path) / 1e6))
    if verbose:
        print("tasti non mappati piu' frequenti:")
        print("  " + "  ".join("%s(%d)" % kv for kv in unmapped.most_common(120)))


if __name__ == "__main__":
    main()
