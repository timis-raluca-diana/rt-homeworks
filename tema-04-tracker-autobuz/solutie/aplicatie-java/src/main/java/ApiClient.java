import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

public class ApiClient {
    private static final String BASE = "";
    private static final String API_KEY = "";

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();

    public JsonNode get(String path) throws Exception{
        HttpRequest request = HttpRequest.newBuilder(URI.create(BASE + path))
                .header("X-API-Key", API_KEY)
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200){
            throw new RuntimeException("Eroare" + response.statusCode() + ": " + response.body());
        }
        return mapper.readTree(response.body());
    }
}
