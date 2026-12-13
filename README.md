# Taxi Conti

Web app per segnare i km del conducente e calcolare la quota da pagare.

- **Tablet in macchina**: si apre con il link speciale (Area titolare → Tablet). Nessun login, solo la schermata dei km.
- **Titolare**: apre il link normale e accede con email e password. Gestisce storico, prezzo ogni 100 km, cassa benzina, conducenti.

Dati su Supabase. Il file `database.sql` crea tabelle e sicurezza (da eseguire una volta nel SQL Editor).

La chiave nel codice è la *publishable key*: è pubblica per natura. I dati sono protetti dalle regole di sicurezza del database.
