# Tema 04 - Tracker de autobuz
Tracker-ul ajută utilizatorul să urmărească un autobuz real din Cluj-Napoca, cât de aproape este de stația selectată de utilizator și când trebuie să pornească spre stație. Placa ESP32-C3 arată rezultatul pe LED, iar, pentru ca utilizatorul să confirme că a urcat în autobuz, acesta trebuie să apese butonul BOOT.

## Funcționarea aplicației
1. Aplicația Java prezintă un meniu din care utlizatorul alege linia, sensul și stația (din datele reale ale CTP Cluj) și timpul (în minute) în care ar ajunge pe jos la stația aleasă de el.
2. Aplicația primește pozițiile vehiculelor în timp real și îl găsește pe cel mai apropiat care se îndreaptă spre stație.
3. La fiecare 2 secunde, aplicația trimite plăcii prin MQTT o stare și distanța în metri. 
4. Placa arată starea pe LED: cu cât autobuzul e mai aproape, cu atât LED-ul clipește mai repede. În momentul în care utilizatorul ar trebui să plece spre stație, pentru a-l atenționa, LED-ul clipește foarte repede. 
5. Când utilizatorul urcă în autobuz, utilizatorul apasă butonul BOOT. Placuța trimite `BOARDED`, iar aplicația oprește urmărirea.

## Arhitectura sistemului

```mermaid
flowchart LR
    CTP["CTP Cluj live<br/>(serverul cursului)"]
    RMQ(["RabbitMQ<br/>control.aut.utcluj.ro:11156"])
    APP["Aplicația Java<br/>(VehicleConsumer)"]
    MQTT(["Broker MQTT<br/>control.aut.utcluj.ro:11188"])
    ESP["ESP32-C3 Super Mini<br/>(tracker)"]

    CTP -- "exchange cluj.vehicles<br/>poziții vehicule" --> RMQ
    RMQ -- "coadă proprie,<br/>temporară" --> APP
    CTP -- "API REST<br/>linii, sensuri, stații" --> APP
    APP -- "commands<br/>stare și distanța" --> MQTT
    MQTT -- "commands" --> ESP
    ESP -- "events<br/>BOARDED" --> MQTT
    MQTT -- "events" --> APP
```

- Pozițiile vehiculelor vin din RabbitMQ, din exchange-ul `cluj.vehicles`. Liniile, sensurile și stațiile vin din API-ul REST.
- Legătura cu placuța se face prin MQTT, pe brokerul cursului, cu topic-urile sub `ssatr/timis-raluca/`.
- Aplicația se ocupă de alegerea autobuzului, distanța, sensul și starea în care se află autobuzul, iar placa doar afișează și trimite confirmarea, neștiind nimic despre linii, stații sau coordonate.

## Mesajele MQTT

| Direcție | Topic | Mesaj | Exemplu |
|---|---|---|---|
| aplicație → placă | `ssatr/timis-raluca/devices/esp32-4ba528/commands` | `STARE;distanța_în_metri` | `LEAVE_NOW;1050` |
| placă → aplicație | `ssatr/timis-raluca/devices/esp32-4ba528/events` | `BOARDED` | `BOARDED` |

Aplicația trimite mesaje la fiecare 2 secunde. Stările posibile:

| Stare | Când o trimite aplicația |
|---|---|
| `NO_BUS` | niciun autobuz pe sensul ales nu se apropie de stație |
| `TRACKING` | cel mai apropiat autobuz se apropie, dar e încă departe |
| `LEAVE_NOW` | autobuzul e la mai puțin de distanța parcursă de autobuz în timpul în care utilizatorul ajunge pe jos la stație (momentul în care trebuie să plece) |
| `ARRIVING` | autobuzul e la mai puțin de 150 m de stație |

Placa mai are două stări interne, care nu vin prin MQTT: `NO_DATA` (nu a primit niciun mesaj de 30 de secunde) și `BOARDED` (utilizatorul a confirmat că a urcat).

## Aplicația Java

Clase: 

| Clasă | Rol |
|---|---|
| `VehicleConsumer` | programul principal: meniul, consumatorul RabbitMQ, registrul vehiculelor și bucla care trimite starea |
| `Menu` | alegerea liniei, a sensului și a stației |
| `ApiClient` | cereri HTTP către API-ul REST (cheia în headerul `X-API-Key`) |
| `Geo` | distanța în metri între două puncte GPS |
| `MqttLink` | conexiunea MQTT: publică starea, ascultă `BOARDED` |

Funcționare: 
1. `Menu` cere liniile, apoi sensul și stația liniei alese, dintr-o lista afișată în meniu. Linia se alege după numărul de pe autobuz.
2. `VehicleConsumer` se conectează la RabbitMQ și primește câte un mesaj JSON pentru fiecare poziție nouă a fiecărui vehicul.
3. Mesajele de pe alte linii sunt ignorate. Pentru fiecare vehicul de pe linia aleasă, aplicația ține minte ultima poziție într-un `ConcurrentHashMap`. Odată cu poziția nouă, calculează și dacă vehiculul se apropie sau se îndepărtează, comparând distanța până la stație cu cea din poziția anterioară.
4. O buclă care rulează la fiecare 2 secunde parcurge registrul și alege vehiculul cel mai apropiat, ignorând vehiculele care:
   - circulă pe celălalt sens sau nu au sens de mers (`trip_id` diferit sau lipsă);
   - se îndepărtează de stație (au trecut deja de ea);
   - nu au mai raportat nicio poziție de 3 minute (ghidul de integrare spune că vehiculele retrase nu sunt anunțate, ci doar încetează să mai trimită).
5. Din distanța vehiculului ales, aplicația stabilește starea:
   - sub 150 m: `ARRIVING`;
   - sub distanța de plecare: `LEAVE_NOW`;
   - altfel: `TRACKING`;
   - dacă nu există niciun vehicul: `NO_BUS`.
6. Starea și distanța se publică pe MQTT. Când sosește `BOARDED`, bucla se oprește, iar aplicația își închide conexiunile.

Distanța de plecare se calculează din timpul de mers pe jos introdus de utilizator (implicit 5 minute), presupunând o viteză medie a autobuzului de 4 m/s (aprox. 14 km/h, cu opriri): `minute × 60 × 4`. Pentru 5 minute rezultă 1200 m.

## Tracker-ul ESP32-C3

### Taskurile

| Task | Tip | Eliberare | Ce face | Prioritate |
|---|---|---|---|---|
| `led_task` | periodic | T = 100 ms, așteptare absolută (`xTaskDelayUntil`) | citește starea și comandă LED-ul după tiparul stării | 5 |
| `message_task` | sporadic | sosirea unui mesaj în coada mesajelor | desparte mesajul (`STARE;distanța`) și actualizează starea | 4 |
| `button_task` | sporadic | o apăsare în coada butonului; interval minim între sosiri 1000 ms | respinge apăsările prea dese, schimbă starea și publică `BOARDED` | 3 |
| `button_isr` | întrerupere | frontul descrescător pe GPIO9 | pune apăsarea (cu momentul ei) în coada butonului și atât | – |

- `led_task` este singurul task periodic. Clipirea trebuie să aibă un ritm regulat, iar perioada de 100 ms dă o rezoluție suficientă pentru cele mai rapide tipare (200 ms). Are prioritatea cea mai mare, pentru ca un job să nu fie întârziat de celelalte taskuri.
- `message_task` și `button_task` sunt sporadice: stau blocate în `xQueueReceive` și nu consumă procesor cât așteaptă. Au priorități mai mici, pentru că nu au termene stricte.
- Rutina de întrerupere pune apăsarea în coadă, cu momentul ei, luat în ISR. Nu folosește `Serial`, MQTT sau mutex. Restul se face în `button_task`.
- `command_received()` rulează pe task-ul clientului MQTT, copiază textul în coadă (fără blocare) și iese. Parsarea se face în `message_task`.
- Contactele butonului produc mai multe întreruperi la o singură apăsare (bounce). Nu sunt filtrate în ISR: le respinge `button_task`, prin intervalul minim între sosiri.

### LED-ul

| Stare | LED |
|---|---|
| `NO_BUS` | stins |
| `TRACKING`, distanța peste 3000 m | clipire lentă (perioadă 1 s) |
| `TRACKING`, distanța sub 3000 m | clipire medie (perioadă 0,5 s) |
| `LEAVE_NOW` | clipire rapidă (perioadă 0,2 s): trebuie să plece spre stație |
| `ARRIVING` | aprins continuu: autobuzul e aproape de stație |
| `NO_DATA` | două clipiri scurte la fiecare 2 s: aplicația nu a trimis nimic de 30 s |
| `BOARDED` | stins |

### Butonul BOOT

- La prima apăsare, utilizatorul semnalează că a urcat în autobuz. Placa trece în `BOARDED`, stinge LED-ul, ignoră mesajele aplicației și publică `BOARDED` pe `.../events`. Aplicația Java primește mesajul și își oprește urmărirea.
- La a doua apăsare placa iese din `BOARDED` și așteaptă un mesaj nou de la aplicație (pentru o cursă nouă).
- Apăsările la mai puțin de 1 secundă distanță una de alta sunt respinse (mesaj pe Serial).

## Rulare

**Datele de acces nu sunt în repository.** Înainte de rulare se completează:

| Ce se completează | Unde se completează |
|---|---|
| utilizatorul și parola RabbitMQ | `RABBIT_USER`, `RABBIT_PASS` în `VehicleConsumer.java` |
| cheia API | `API_KEY` în `ApiClient.java` |
| rețeaua Wi-Fi | `WIFI_SSID`, `WIFI_PASSWORD` în `esp32_tracker/config.h` |
| numele studentului | `STUDENT` în `config.h` și în `MqttLink.java` (același) |
| ID-ul plăcii | `DEVICE_ID` în `MqttLink.java` (apare pe Serial la pornirea plăcii) |

**Placa:**
1. Se deschide `esp32_tracker/esp32_tracker.ino` în Arduino IDE.
2. Placa: `ESP32C3 Dev Module`, `USB CDC On Boot: Enabled`.
3. Upload, apoi Serial Monitor la 115200 baud. Placa afișează ID-ul, se conectează la Wi-Fi și la broker.

**Aplicația:**
```
cd aplicatie-java
mvn -q compile exec:java
```
(sau se rulează clasa `VehicleConsumer` din IntelliJ). Aplicația cere în consolă linia, sensul, stația și minutele de mers pe jos până la stația aleasă.

Pentru verificare, cu un client MQTT (de exemplu MQTTX) abonat la `ssatr/timis-raluca/#` se văd mesajele `STARE;distanța` la fiecare 2 secunde, iar la apăsarea BOOT apare `BOARDED` pe `.../events`. Placa poate fi testată și fără aplicație, publicând manual mesaje pe `.../commands`, de exemplu `LEAVE_NOW;800` sau `ARRIVING;80`.