#include "config.h"
#include "connection.h"

enum TrackState { NO_DATA, NO_BUS, TRACKING, LEAVE_NOW, ARRIVING, BOARDED};
const char* const STATE_NAMES[] = { "NO_DATA", "NO_BUS", "TRACKING", "LEAVE_NOW", "ARRIVING", "BOARDED"};

struct SharedState { 
  TrackState state;
  int32_t distance_m;
  uint32_t last_msg_ms;
};
SharedState g_state;
SemaphoreHandle_t g_mutex;

struct Message{ 
  char text[COMMAND_MAX_LEN];
};
QueueHandle_t g_msg_queue;

struct ButtonPress{
  TickType_t tick;
};
QueueHandle_t g_button_queue;

void command_received(const char* text){
  Message m;
  strncpy(m.text, text, sizeof(m.text) - 1);
  m.text[sizeof(m.text) - 1] = '\0';
  xQueueSend(g_msg_queue, &m, 0);
}

void IRAM_ATTR button_isr(void){
  ButtonPress press = {xTaskGetTickCountFromISR()};
  BaseType_t woken = pdFALSE;
  xQueueSendFromISR(g_button_queue, &press, &woken);
  portYIELD_FROM_ISR(woken);
}

void button_task(void* pv){
  (void)pv;
  TickType_t last_accepted = 0;
  bool has_last = false;
  ButtonPress press;

  for(;;){
    xQueueReceive(g_button_queue, &press, portMAX_DELAY);
    if(has_last && (press.tick - last_accepted) * portTICK_PERIOD_MS < MIN_INTERARRIVAL_MS) {
      Serial.println("[button] apasare respinsa");
      continue;
    }
    has_last = true;
    last_accepted = press.tick;

    bool boarded;
    xSemaphoreTake(g_mutex, portMAX_DELAY);
    if(g_state.state == BOARDED) {
      g_state.state = NO_DATA;
      g_state.last_msg_ms = millis();
      boarded = false;
    } else {
      g_state.state = BOARDED;
      boarded = true;
    }
    xSemaphoreGive(g_mutex);

    if(boarded){
      mqtt_publish("events", "BOARDED");
      Serial.println("[button] BOARDED trimis");
    } else {
      Serial.println("[button] revenire la urmarire");
    }
  }
}

void message_task(void* pv){
  (void)pv;
  Message m;
  for(;;){
    xQueueReceive(g_msg_queue, &m, portMAX_DELAY);

    char name[16];
    long dist = 0;
    if(sscanf(m.text, "%15[^;];%ld", name, &dist) != 2) {
      Serial.printf("[msg] format invalid: %s\n", m.text);
      continue;
    }
    TrackState st;
    if(strcmp(name, "NO_BUS") == 0) st = NO_BUS;
    else if (strcmp(name, "TRACKING") == 0) st = TRACKING;
    else if (strcmp(name, "LEAVE_NOW") == 0) st = LEAVE_NOW;
    else if (strcmp(name, "ARRIVING") == 0) st = ARRIVING;
    else {
      Serial.printf("[msg] stare necunoscuta: %s\n", name);
      continue;
    }

    xSemaphoreTake(g_mutex, portMAX_DELAY);
    if (g_state.state != BOARDED) {
      g_state.state = st;
      g_state.distance_m = dist;
      g_state.last_msg_ms = millis();
    }
    xSemaphoreGive(g_mutex);

    Serial.printf("[msg] stare=%s distanta=%ld m\n", STATE_NAMES[st], dist);
  }
}

void led_task(void* pv){
  (void)pv;
  TickType_t last = xTaskGetTickCount();

  for(;;){
    xSemaphoreTake(g_mutex, portMAX_DELAY);
    SharedState s = g_state;
    xSemaphoreGive(g_mutex);

    uint32_t now = millis();
    TrackState st = s.state;
    if(st != BOARDED && now - s.last_msg_ms > DATA_TIMEOUT_MS) st = NO_DATA;

    bool on = false;
    switch (st) {
      case NO_DATA: {
        uint32_t phase = now % 2000;
        on = (phase < 100) || (phase >= 300 && phase < 400);
        break;
      }
      case TRACKING:{
        uint32_t period = BLINK_FAST_MS;
        if(s.distance_m > FAR_M) period = BLINK_SLOW_MS;
        on = (now % period) < (period / 2);
        break;
      }
      case LEAVE_NOW: {
        on = (now % BLINK_FAST_MS) < (BLINK_FAST_MS/2);
        break;
      }
      case ARRIVING: {
        on = true;
        break;
      }
      default: {
        on = false;
        break;
      }
    }
    digitalWrite(LED_PIN, on ? LOW : HIGH);
    xTaskDelayUntil(&last, pdMS_TO_TICKS(LED_PERIOD_MS));
  }
}

void setup() {
  Serial.begin(115200);
  Serial.setTxTimeoutMs(0);
  uint32_t t = millis();
  while(!Serial && millis() - t < 3000) delay(10);
  delay(200);
  Serial.printf("=== tema 04: STUDENT %s, DEVICE_ID %s ===\n", STUDENT, DEVICE_ID);

  wifi_connect();
  time_sync();

  pinMode(LED_PIN, OUTPUT);
  digitalWrite(LED_PIN, HIGH);

  g_mutex = xSemaphoreCreateMutex();
  g_msg_queue = xQueueCreate(8, sizeof(Message));
  g_state.state = NO_DATA;
  g_state.distance_m = 0;
  g_state.last_msg_ms = millis();

  g_button_queue = xQueueCreate(8, sizeof(ButtonPress));
  pinMode(BUTTON_PIN, INPUT_PULLUP);

  mqtt_start();

  xTaskCreate(message_task, "mesaje", 4096, NULL, 4, NULL);
  xTaskCreate(led_task, "led", 4096, NULL, 5, NULL);
  xTaskCreate(button_task, "buton", 4096, NULL, 3, NULL);
  attachInterrupt(digitalPinToInterrupt(BUTTON_PIN), button_isr, FALLING);

}

void loop() {
  delay(1000);
}
