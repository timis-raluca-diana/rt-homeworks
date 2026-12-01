import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.function.Function;

public class Menu {
    public static Selection choose(ApiClient api, Scanner in) throws Exception{
        System.out.print("Numarul liniei: ");
        String wanted = in.nextLine().trim();
        List<JsonNode> matches = new ArrayList<>();
        for(JsonNode l : api.get("/api/lines").path("lines")){
            if (l.path("line").asText().equalsIgnoreCase(wanted)) matches.add(l);
        }
        if (matches.isEmpty()) throw new IllegalStateException("Nu exista linia " + wanted);
        JsonNode line = pick(matches, in, "Alege linia", l -> l.path("name").asText() + " ("
                + l.path("type").asText() + ")");
        int routeId = line.path("route_id").asInt();

        JsonNode detail = api.get("/api/line?route_id=" + routeId);
        List<JsonNode> dirs = new ArrayList<>();
        detail.path("directions").forEach(dirs::add);
        JsonNode dir = pick(dirs, in, "Alege sensul", d -> "spre " + d.path("headsign").asText());

        List<JsonNode> stops = new ArrayList<>();
        dir.path("stops").forEach(stops::add);
        JsonNode stop = pick(stops, in, "Alege statia", s->s.path("name").asText());

        return new Selection(routeId, dir.path("trip_id").asText(), stop.path("lat").asDouble(),
                stop.path("lon").asDouble());
    }

    private static JsonNode pick(List<JsonNode> items, Scanner in, String title, Function<JsonNode, String> label){
        if (items.size() == 1) return items.get(0);
        for (int i = 0; i < items.size(); i++){
            System.out.println((i+1) + ". " + label.apply(items.get(i)));
        }
        System.out.print(title + " (1-" + items.size() + "): ");
        int idx = Integer.parseInt(in.nextLine().trim()) - 1;
        return items.get(idx);
    }
}
record Selection(int routeId, String tripId, double stopLat, double stopLon){}
