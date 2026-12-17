# WelfareVeneto

App Android **non ufficiale** per il portale welfare `sssregioneveneto.welfare.it`.

> Questa app non è realizzata, approvata o supportata dalla Regione Veneto né dal gestore della piattaforma welfare. È un progetto personale e gratuito, distribuito così com'è.

## Cosa fa

- **Tutto il portale nell'app**: buoni acquisto, ordini, portafoglio, mappa dei negozi e acquisti funzionano come sul sito, a schermo intero.
- **Accesso salvato**: entri una volta con le tue credenziali del portale e resti collegato finché il sito non chiude la sessione.
- **Barra delle schede** in basso: Portale, Tutti i buoni, Saldo.
- **Tutti i buoni**: un'unica lista con i buoni di "Per tutti i giorni" e "Shopping" (cataloghi completi e sotto-categorie), con ricerca per nome, filtri e ordinamento per nome o prezzo. Toccando un buono si apre la sua pagina nel portale per l'acquisto.
- **Il mio saldo**: credito disponibile, speso, data di scadenza e ultima ricarica.
- **Notifiche**:
  - quando arriva una **ricarica**;
  - quando il credito sta per **scadere** (30, 7 e 1 giorno prima);
  - quando serve **rifare l'accesso**.
- **Widget** per la schermata home con saldo disponibile e prossima scadenza.
- **Scorciatoie "Saldo" e "Tutti i buoni"**: tieni premuta l'icona dell'app.
- **Codice OTP automatico**: quando arriva l'SMS col codice di accesso, Android chiede "Consentire a WelfareVeneto di leggere questo messaggio?". Tocca **Consenti** e il codice viene inserito e confermato da solo. L'app non ha il permesso di leggere gli SMS: vede solo quel messaggio, solo durante il login e solo col tuo consenso (servono i servizi Google Play).
- **Download** dei buoni (PDF) nella cartella `Download/WelfareVeneto`.

## Installazione

1. Apri la pagina [Releases](../../releases/latest) dal telefono.
2. Scarica il file `WelfareVeneto-v1.0.X.apk`.
3. Aprilo e consenti l'installazione da questa fonte, se Android lo chiede.
4. Alla prima apertura accedi con email e password del portale.

Per aggiornare, installa la nuova versione sopra quella vecchia: dati e accesso restano.

Requisiti: Android 8.0 o successivo.

## Sicurezza

- **Solo HTTPS**: i link `http://` passano in automatico a HTTPS, i contenuti non cifrati sono bloccati e un certificato non valido blocca la pagina.
- **Siti esterni in evidenza**: fuori da `welfare.it` (es. pagine di pagamento) compare una barra gialla con il dominio reale.
- **Ponte limitato**: il salvataggio dei buoni accetta richieste solo dalle pagine del portale.
- **Notifiche discrete**: sulla schermata di blocco non mostrano importi.
- **Esci**: nella schermata Saldo chiude la sessione e cancella i dati salvati sul telefono.

## Privacy

- Email e password le scrivi direttamente nella pagina del portale: l'app non le legge e non le salva.
- L'app comunica solo con i server del portale welfare (`*.welfare.it`). Non usa server propri, pubblicità o statistiche.
- Per le notifiche, ogni qualche ora l'app legge il tuo saldo usando la sessione aperta. Il dato resta solo sul telefono.

## Come viene compilata

Ogni modifica al ramo `main` avvia **GitHub Actions**, che compila l'APK e la pubblica in Releases.

Le APK pubblicate sono firmate con una chiave privata, conservata nei secrets del repository e mai nel codice:

- `SIGNING_KEYSTORE_BASE64`
- `SIGNING_STORE_PASSWORD`
- `SIGNING_KEY_ALIAS`
- `SIGNING_KEY_PASSWORD`

Senza questi secrets (per esempio in un fork) il workflow compila comunque, con la chiave di debug, ma non pubblica release.

## Problemi noti

Se dopo il login compare "Ooops… errore inaspettato", probabilmente un ad-blocker (AdGuard, Blokada, moduli hosts…) blocca un servizio del portale. Aggiungi alla whitelist `welfare.it`, `analytics.welfare.it` e `amazoncognito.com`.

## Licenza

MIT. Vedi [LICENSE](LICENSE).
