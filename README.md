# WelfareVeneto

App Android **non ufficiale** per il portale welfare `sssregioneveneto.welfare.it`.

> Questa app non è realizzata, approvata o supportata dalla Regione Veneto né dal gestore della piattaforma welfare. È un progetto personale e gratuito, distribuito così com'è.

## Cosa fa

- **Tutto il portale nell'app**: buoni acquisto, ordini, portafoglio, mappa dei negozi e acquisti funzionano come sul sito, a schermo intero.
- **Accesso salvato**: entri una volta con le tue credenziali del portale e resti collegato finché il sito non chiude la sessione.
- **Il mio saldo**: schermata veloce (pulsante **€** in basso a sinistra) con credito disponibile, speso, data di scadenza e ultima ricarica.
- **Notifiche**:
  - quando arriva una **ricarica**;
  - quando il credito sta per **scadere** (30, 7 e 1 giorno prima);
  - quando serve **rifare l'accesso**.
- **Widget** per la schermata home con saldo disponibile e prossima scadenza.
- **Scorciatoia "Saldo"**: tieni premuta l'icona dell'app.
- **Download** dei buoni (PDF) nella cartella `Download/WelfareVeneto`.

## Installazione

1. Apri la pagina [Releases](../../releases/latest) dal telefono.
2. Scarica il file `WelfareVeneto-v1.0.X.apk`.
3. Aprilo e consenti l'installazione da questa fonte, se Android lo chiede.
4. Alla prima apertura accedi con email e password del portale.

Per aggiornare, installa la nuova versione sopra quella vecchia: dati e accesso restano.

Requisiti: Android 8.0 o successivo.

## Privacy

- Email e password le scrivi direttamente nella pagina del portale: l'app non le legge e non le salva.
- L'app comunica solo con i server del portale welfare (`*.welfare.it`). Non usa server propri, pubblicità o statistiche.
- Per le notifiche, ogni qualche ora l'app legge il tuo saldo usando la sessione aperta. Il dato resta solo sul telefono.

## Come viene compilata

Ogni modifica al ramo `main` avvia **GitHub Actions**, che compila l'APK e la pubblica in Releases.

L'APK è firmata con la chiave in `signing/public.jks`, inclusa apposta nel repository: così ogni nuova versione si installa sopra la precedente. Chi preferisce una chiave privata può aggiungere questi secrets nelle impostazioni del repository, e il workflow userà quella:

- `SIGNING_KEYSTORE_BASE64`
- `SIGNING_STORE_PASSWORD`
- `SIGNING_KEY_ALIAS`
- `SIGNING_KEY_PASSWORD`

Attenzione: se cambi chiave, chi ha già installato l'app dovrà disinstallarla prima di installare la nuova versione.

## Licenza

MIT. Vedi [LICENSE](LICENSE).
