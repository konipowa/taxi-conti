# Taxi Conti

Web app per segnare i km del conducente e calcolare la quota da pagare.

- **Tablet in macchina**: si apre con il link speciale (Area titolare → Tablet). Nessun login, solo la schermata dei km.
- **Titolare**: apre il link normale e accede con email e password. Gestisce storico, prezzo ogni 100 km, cassa benzina, conducenti.

Dati su Supabase. Il file `database.sql` crea tabelle e sicurezza (da eseguire una volta nel SQL Editor).

La chiave nel codice è la *publishable key*: è pubblica per natura. I dati sono protetti dalle regole di sicurezza del database.

## App Android (APK)

GitHub crea l'APK da solo (cartella `android/`, workflow `Crea APK`).
Link fisso per scaricare sempre l'ultima versione:

https://github.com/konipowa/taxi-conti/releases/latest/download/TaxiKm.apk

L'APK apre la web app: grafica e funzioni si aggiornano senza reinstallare.
Primo avvio sul tablet: il titolare entra, va su **Tablet → Usa questo dispositivo come tablet del taxi**.

Taxi Map (app del cliente su https://taxi-map.netlify.app) viene impacchettata insieme:

https://github.com/konipowa/taxi-conti/releases/latest/download/TaxiMap.apk
