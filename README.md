# Taxi Conti

App di bordo per un taxi: segna i km del conducente, calcola la quota da pagare e tiene i conti di benzina e spese. In più, una mappa di guida pensata per la notte.

Nata per un'attività di taxi di famiglia e **in uso ogni giorno** sul tablet di bordo.

## Cosa fa

- **Tablet in macchina**: si apre con un link speciale, senza login. Il conducente vede solo la schermata dei km.
- **Area titolare**: accesso con email e password. Storico, prezzo ogni 100 km, cassa benzina, gestione conducenti.
- **App Android** che si aggiorna da sola, senza reinstallare.
- **Taxi Map**: mappa di guida per la notte, anche senza internet in Friuli Venezia Giulia, con le corsie preferenziali di tutta Italia.

## Tecnologia

- Web app (PWA) in HTML e JavaScript, ospitata su GitHub Pages
- [Supabase](https://supabase.com/) per login e database, con regole di sicurezza per riga (RLS)
- APK Android costruito in automatico da GitHub Actions
- Mappe con MapLibre e PMTiles, dati OpenStreetMap aggiornati ogni mese da un workflow automatico
- Progettata e sviluppata con l'aiuto dell'IA

## Come si usa

Il file `database.sql` crea tabelle e sicurezza (da eseguire una volta nel SQL Editor di Supabase).

La chiave nel codice è la *publishable key*: è pubblica per natura. I dati sono protetti dalle regole di sicurezza del database.

## App Android (APK)

GitHub crea l'APK da solo (cartella `android/`, workflow `Crea APK`).
Link fisso per scaricare sempre l'ultima versione:

https://github.com/konipowa/taxi-conti/releases/latest/download/TaxiKm.apk

L'APK apre la web app: grafica e funzioni si aggiornano senza reinstallare.
Primo avvio sul tablet: il titolare entra, va su **Tablet → Usa questo dispositivo come tablet del taxi**.

Taxi Map (app del cliente su https://taxi-map.netlify.app) viene impacchettata insieme:

https://github.com/konipowa/taxi-conti/releases/latest/download/TaxiMap.apk

## Taxi Map (nuova)

Mappa per la guida, pensata per la notte: `mappa/` → https://konipowa.github.io/taxi-conti/mappa/

- Mappa OpenStreetMap (Italia, Slovenia, Croazia e resto d'Europa) online, con memoria delle zone già viste.
- Friuli Venezia Giulia completo **dentro l'APK** (funziona senza internet).
- Preferenziali di tutta Italia (dati OpenStreetMap, aggiornati ogni mese dal workflow `Dati mappa`).
- Via attuale in grande, velocità, modalità notte automatica, posizione stimata in galleria.

---

© Nico (Kamy) — tutti i diritti riservati. Il codice è visibile ma non può essere copiato o riusato senza permesso. Le librerie di terze parti (MapLibre, PMTiles, font) mantengono le loro licenze. Mappe © contributori OpenStreetMap.
