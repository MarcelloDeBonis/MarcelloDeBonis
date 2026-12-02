# Telecomando Universale

App Android che trasforma il telefono in un telecomando a infrarossi universale.
È nata per comandare un TV/monitor **Inno-Hit**, una marca che non compare nei
database pubblici di codici: per questo l'app ha una **ricerca automatica** che
prova i codici uno alla volta finché il dispositivo reagisce.

## Scaricare l'app

**[⬇ TelecomandoUniversale.apk](https://github.com/MarcelloDeBonis/MarcelloDeBonis/raw/ccr-61d3ca0d-dpvlca/telecomando-universale/release/TelecomandoUniversale.apk)**

Apri il link dal telefono, scarica il file e aprilo. Android chiederà di
consentire l'installazione da fonti sconosciute per il browser usato.

> Serve un telefono con **emettitore a infrarossi** (IR blaster): ad esempio
> molti Xiaomi, Redmi, POCO, Huawei e Honor. Senza emettitore l'app si apre ma
> avvisa che non può inviare comandi. Android 5.0 o successivo.

## Come si usa

1. Accendi il dispositivo e punta il telefono verso di esso (1–3 metri).
2. Apri l'app e scegli **Ricerca automatica**.
3. Premi **Avvia ricerca**: l'app invia un codice di accensione ogni 1,3 secondi.
4. Appena il dispositivo si spegne premi **Ha reagito!**. Con **Invia di nuovo**
   verifichi il codice; se non reagisce prova **Precedente**.
5. Premi **Usa questo codice** e scegli uno dei profili proposti.
6. Se alcuni tasti non funzionano: menu (tre puntini) → **Profili compatibili**
   e prova il successivo.

In alternativa, **Dispositivi** permette di scegliere il telecomando per
categoria, marca e modello, oppure cercandolo per nome. **Tutti i tasti** elenca
anche i comandi che non hanno un tasto dedicato sul telecomando principale.
Tenendo premuti volume, canali e frecce il comando si ripete.

Se la ricerca su «TV e monitor» (183 codici, circa 4 minuti) non trova nulla,
riprova con «Tutti i dispositivi».

## Cosa contiene

- 2216 telecomandi (TV, monitor, proiettori, decoder, soundbar, lettori, …)
  presi da [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB), licenza CC0.
- Protocolli NEC, NECext, NEC42, Samsung32, RC5, RC5X, RC6, Sony SIRC (12/15/20
  bit), Kaseikyo (Panasonic), RCA e Pioneer, più i segnali registrati «grezzi».
- Nessuna libreria esterna, nessun permesso oltre all'uso degli infrarossi,
  nessuna connessione a Internet.

## Compilare

Servono JDK 17+ e l'SDK Android (piattaforma 35), con `ANDROID_HOME` impostata:

```
./gradlew assembleRelease     # APK in app/build/outputs/apk/release/
./gradlew testDebugUnitTest   # test; salva le schermate in app/build/screenshots/
```

I test avviano le schermate vere con un emettitore finto e controllano i segnali
trasmessi; non sostituiscono la prova con un telefono e un dispositivo reali.

Per rigenerare il database dei codici:

```
git clone --depth 1 https://github.com/Lucaslhm/Flipper-IRDB
python3 tools/build_irdb.py Flipper-IRDB
```

`keystore/telecomando.keystore` è una chiave di firma con password pubblica
(`android`): serve solo perché ogni build possa aggiornare l'app già installata.
Non usarla per pubblicare l'app su uno store.
