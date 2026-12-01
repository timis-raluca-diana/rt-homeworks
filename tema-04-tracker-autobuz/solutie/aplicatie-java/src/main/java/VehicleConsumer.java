import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Scanner;
import java.util.Map;

public class VehicleConsumer {

    private static final String RABBIT_HOST = "";
    private static final int RABBIT_PORT = 1;
    private static final String RABBIT_USER = "";
    private static final String RABBIT_PASS = "";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long STALE_MS = 180_000;
    private static final double BUS_SPEED_MS = 4.0;
    private static double leaveDistanceM;
    private static final double MOVE_MARGIN_M = 20;

    private static int selectedRouteId;
    private static String selectedTripId;
    private static double stopLat;
    private static double stopLon;

    private static final Map<Long, VehiclePos> vehicles = new ConcurrentHashMap<>();
    private static volatile boolean boarded = false;

    public static void main(String[] args) throws Exception{
        Scanner in = new Scanner(System.in);

        Selection sel = Menu.choose(new ApiClient(), in);
        selectedRouteId = sel.routeId();
        selectedTripId = sel.tripId();
        stopLat = sel.stopLat();
        stopLon = sel.stopLon();

        int walkMin = 5;
        System.out.print("In cate minute ajungi pe jos la statie: ");
        String w = in.nextLine().trim();
        if (!w.isEmpty()) walkMin = Integer.parseInt(w);
        leaveDistanceM = walkMin * 60 * BUS_SPEED_MS;
        System.out.println("Urmaresc route_id " + selectedRouteId + ", sensul " + selectedTripId + ". Pleci spre statie cand autobuzul la "
                + Math.round(leaveDistanceM) + " m.");

        ConnectionFactory factory = new ConnectionFactory();
        factory.setHost((RABBIT_HOST));
        factory.setPort((RABBIT_PORT));
        factory.setUsername((RABBIT_USER));
        factory.setPassword((RABBIT_PASS));

        Connection connection = factory.newConnection();
        Channel channel = connection.createChannel();

        String exchange = "cluj.vehicles";
        channel.exchangeDeclare(exchange, "fanout");
        String queue = channel.queueDeclare().getQueue();
        channel.queueBind(queue, exchange, "");

        System.out.println("Astept mesaje...");
        channel.basicConsume(queue, true, (tag, delivery) -> {
            String text = new String(delivery.getBody(), StandardCharsets.UTF_8);
            JsonNode v =MAPPER.readTree(text);

            int routeId = v.path("route_id").asInt(-1);
            if(routeId != selectedRouteId) return;

            long id = v.path("id").asLong(-1);
            double lat = v.path("lat").asDouble();
            double lon = v.path("lon").asDouble();

            boolean approaching = true;
            VehiclePos old = vehicles.get(id);
            if (old != null) {
                double dNew = Geo.distanceM(lat, lon, stopLat, stopLon);
                double dOld = Geo.distanceM(old.lat(), old.lon(), stopLat, stopLon);
                if (dNew < dOld - MOVE_MARGIN_M) approaching = true;
                else if (dNew > dOld + MOVE_MARGIN_M) approaching = false;
                else approaching = old.approaching();
            }
            vehicles.put(id, new VehiclePos(id, v.path("line").asText("?"),
                    v.path(("trip_id")).asText("-"), lat, lon, approaching,
                    System.currentTimeMillis()));
        }, tag -> { });

        MqttLink mqtt = new MqttLink();
        mqtt.onBoarded(() -> boarded = true);

        while(!boarded){
            Thread.sleep(2000);
            long now = System.currentTimeMillis();

            VehiclePos best = null;
            double bestD = Double.MAX_VALUE;
            for(VehiclePos p : vehicles.values()){
                if(!p.tripId().equals(selectedTripId)) continue;
                if(!p.approaching()) continue;
                if (now - p.updatedMs() > STALE_MS) continue;
                double d = Geo.distanceM(p.lat(), p.lon(), stopLat, stopLon);
                if(d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
            String state;
            long distance;
            if (best == null){
                state = "NO_BUS";
                distance = 0;
                System.out.println("niciun vehicul pe sensul" + selectedTripId);
            } else {
                distance = Math.round(bestD);
                if (distance < 150) state = "ARRIVING";
                else if (distance <= leaveDistanceM) state = "LEAVE_NOW";
                else state = "TRACKING";
                System.out.printf("cel mai aproape: id=%d la %d m%n", best.id(), distance, state);
            }
            mqtt.publishState(state, distance);
        }
        System.out.println("Ai urcat in autobuz.");
        mqtt.close();
        connection.close();
    }
}

record VehiclePos(long id, String line, String tripId, double lat, double lon, boolean approaching, long updatedMs){}
