import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.nio.charset.StandardCharsets;

public class MqttLink {
    private static final String BROKER = "";
    private static final String STUDENT = "timis-raluca";
    private static final String DEVICE_ID = "";
    private static final String EVENTS_TOPIC = "ssatr/" + STUDENT + "/devices/" + DEVICE_ID + "/events";

    private final MqttClient client;

    public MqttLink() throws MqttException{
        client = new MqttClient(BROKER, STUDENT + "-tracker-app", new MemoryPersistence());
        client.connect();
    }

    public void publishState(String state, long distanceM) throws MqttException{
        String topic = "ssatr/" + STUDENT + "/devices/" + DEVICE_ID + "/commands";
        String payload = state + ";" + distanceM;
        client.publish(topic, new MqttMessage(payload.getBytes(StandardCharsets.UTF_8)));
    }

    public void onBoarded(Runnable action) throws MqttException{
        client.subscribe(EVENTS_TOPIC, (topic, message) -> {
            String text = new String(message.getPayload(), StandardCharsets.UTF_8);
            if (text.equals("BOARDED")) action.run();
        });
    }

    public void close() throws MqttException {
        client.disconnect();
        client.close();
    }
}
