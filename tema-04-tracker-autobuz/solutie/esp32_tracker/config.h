// Setările semaforului și numele topic-urilor MQTT.
//
// Brokerul este partajat de toți studenții. Înlocuiți STUDENT cu numele vostru
// (fără spații sau diacritice), identic cu Config.STUDENT din dashboard.

#pragma once

#include <Arduino.h>

// Rețeaua Wi-Fi. ESP32-C3 merge doar pe 2.4 GHz. "iot-demo" este rețeaua din
// laborator; acasă puneți aici rețeaua voastră sau hotspot-ul telefonului.
const char* const WIFI_SSID = "iot-demo";
const char* const WIFI_PASSWORD = "!demo123";

const char* const BROKER_URI = "mqtt://control.aut.utcluj.ro:11188";

// serverul de la care placa ia ora exactă (SNTP), pentru timestamp-uri
const char* const NTP_SERVER = "pool.ntp.org";

const char* const STUDENT = "timis-raluca";

// ID-ul device-ului, folosit în topic-uri și în mesaje: "esp32-" urmat de
// ultimele 6 cifre hexa ale adresei MAC a plăcii, de exemplu "esp32-a1b2c3".
// Se citește la pornire (connection.cpp) și se afișează pe Serial.
extern const char* const DEVICE_ID;

// Pinii plăcii ESP32-C3 Super Mini
const int BUTTON_PIN = 9;  // butonul BOOT: LOW cât timp este apăsat (INPUT_PULLUP)
const int LED_PIN = 8;     // LED-ul albastru de pe placă: aprins pe LOW

// Taskul LED (periodic): cat de des isi actualizeaza LED-ul
const uint32_t LED_PERIOD_MS = 100;

// Daca nu soseste niciun mesaj de la aplicatie atat timp, LED-ul semnaleaza "fara date"
const uint32_t DATA_TIMEOUT_MS = 30000;

// Clipirea in starea TRACKING, dupa distanta pana la autobus (in m):
//cu cat e mai aproape, cu atat clipeste mai repede
const int32_t FAR_M = 3000;

const uint32_t BLINK_SLOW_MS = 1000;
const uint32_t BLINK_MID_MS = 500;
const uint32_t BLINK_FAST_MS = 200;

// intervalul minim între sosiri pentru taskul sporadic (apăsările butonului)
const uint32_t MIN_INTERARRIVAL_MS = 1000;

// Scrie în buf topic-ul "ssatr/<STUDENT>/devices/<DEVICE_ID>/<kind>". kind este:
//   "commands"  aplicatie -> placa
//   "events"    placa -> aplicatie: "BOARDED" (butonul BOOT)
//
//   char topic[80];
//   make_topic(topic, sizeof(topic), "lights");
inline void make_topic(char* buf, size_t size, const char* kind) {
    snprintf(buf, size, "ssatr/%s/devices/%s/%s", STUDENT, DEVICE_ID, kind);
}
