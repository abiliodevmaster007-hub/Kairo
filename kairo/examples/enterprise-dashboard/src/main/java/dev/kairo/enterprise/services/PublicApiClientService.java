package dev.kairo.enterprise.services;

import dev.kairo.api.extension.KairoService;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/**
 * Real HTTP client service querying JSONPlaceholder public REST API for testing and data integration.
 */
public final class PublicApiClientService implements KairoService {
    public static final String SERVICE_ID = "enterprise.public_api";

    @Override
    public String serviceId() {
        return SERVICE_ID;
    }

    public CompletableFuture<String> fetchUsersJsonAsync() {
        return CompletableFuture.supplyAsync(() -> {
            try {
                URL url = new URL("https://jsonplaceholder.typicode.com/users");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    return sb.toString();
                }
            } catch (Exception ex) {
                return "[Error fetching API: " + ex.getMessage() + "]";
            }
        });
    }
}
