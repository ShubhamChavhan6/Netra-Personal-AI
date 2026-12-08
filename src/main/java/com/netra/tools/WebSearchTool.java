package com.netra.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.P;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * WebSearchTool — NETRA's internet gateway supporting both Tavily AI Search
 * and DuckDuckGo.
 *
 * When a Tavily API key is provided, uses Tavily's LLM-optimized search.
 * When absent or on failure, falls back seamlessly to DuckDuckGo Instant Answers.
 */
public class WebSearchTool {

    private static final Logger log = LoggerFactory.getLogger(WebSearchTool.class);

    private static final String DDG_API_URL = "https://api.duckduckgo.com/";
    private static final String TAVILY_API_URL = "https://api.tavily.com/search";
    private static final int TIMEOUT_SECONDS = 10;

    private volatile HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String tavilyApiKey;

    public WebSearchTool() {
        this("");
    }

    public WebSearchTool(String tavilyApiKey) {
        this.tavilyApiKey = tavilyApiKey == null ? "" : tavilyApiKey.trim();
        this.objectMapper = new ObjectMapper();
        // httpClient is lazy-initialized on first use (avoids loopback failure at startup)
    }

    /** Lazy-initializes HttpClient on first actual network request. */
    private HttpClient httpClient() {
        if (httpClient == null) {
            synchronized (this) {
                if (httpClient == null) {
                    httpClient = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(TIMEOUT_SECONDS))
                            .followRedirects(HttpClient.Redirect.NORMAL)
                            .build();
                }
            }
        }
        return httpClient;
    }

    @Tool("Searches the web for up-to-date information. Use this for factual questions about "
            + "current events, software versions, prices, documentation, or anything that may "
            + "have changed recently.")
    public String searchWeb(@P("The search query") String query) {
        // If Tavily API key is available, use Tavily first
        if (!tavilyApiKey.isEmpty() && !tavilyApiKey.equalsIgnoreCase("YOUR_TAVILY_API_KEY_HERE")) {
            try {
                String tavilyResult = searchTavily(query);
                if (tavilyResult != null && !tavilyResult.isBlank()) {
                    return tavilyResult;
                }
            } catch (Exception e) {
                log.warn("[WebSearchTool] Tavily search failed, falling back to DuckDuckGo: {}", e.getMessage());
            }
        }

        return searchDuckDuckGo(query);
    }

    private String searchTavily(String query) throws Exception {
        log.info("[WebSearchTool] Searching Tavily for: '{}'", query);

        Map<String, Object> payload = new HashMap<>();
        payload.put("api_key", tavilyApiKey);
        payload.put("query", query);
        payload.put("search_depth", "basic");
        payload.put("include_answer", true);
        payload.put("max_results", 5);

        String jsonBody = objectMapper.writeValueAsString(payload);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(TAVILY_API_URL))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(TIMEOUT_SECONDS))
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient().send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() == 200) {
            JsonNode root = objectMapper.readTree(response.body());
            StringBuilder sb = new StringBuilder();

            String answer = root.path("answer").asText("").trim();
            if (!answer.isEmpty()) {
                sb.append("**Direct Answer:** ").append(answer).append("\n\n");
            }

            JsonNode results = root.path("results");
            if (results.isArray() && results.size() > 0) {
                sb.append("**Sources & Results:**\n");
                for (JsonNode res : results) {
                    String title = res.path("title").asText("").trim();
                    String content = res.path("content").asText("").trim();
                    String url = res.path("url").asText("").trim();
                    sb.append("• **").append(title).append("**: ").append(content);
                    if (!url.isEmpty()) {
                        sb.append(" (").append(url).append(")");
                    }
                    sb.append("\n");
                }
            }

            if (!sb.isEmpty()) {
                return sb.toString().trim();
            }
        }

        return null;
    }

    private String searchDuckDuckGo(String query) {
        log.info("[WebSearchTool] Searching DuckDuckGo for: '{}'", query);

        try {
            String encodedQuery = URLEncoder.encode(query, StandardCharsets.UTF_8);
            String url = DDG_API_URL + "?q=" + encodedQuery + "&format=json&no_redirect=1&no_html=1";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("User-Agent", "NETRA-PersonalAI/1.0")
                    .timeout(Duration.ofSeconds(TIMEOUT_SECONDS))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient().send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                return "Web search failed — HTTP " + response.statusCode() + " from DuckDuckGo.";
            }

            return parseDdgResponse(response.body(), query);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Web search was interrupted.";
        } catch (Exception e) {
            log.error("[WebSearchTool] Search error: {}", e.getMessage());
            return "ERROR: Web search failed — " + e.getMessage();
        }
    }

    private String parseDdgResponse(String json, String originalQuery) throws Exception {
        JsonNode root = objectMapper.readTree(json);
        StringBuilder sb = new StringBuilder();

        String abstractText = root.path("AbstractText").asText("").trim();
        if (!abstractText.isEmpty()) {
            String abstractSource = root.path("AbstractSource").asText("").trim();
            sb.append("**Summary** (from ").append(abstractSource.isEmpty() ? "DuckDuckGo" : abstractSource).append("):\n");
            sb.append(abstractText).append("\n\n");
        }

        String answer = root.path("Answer").asText("").trim();
        if (!answer.isEmpty()) {
            sb.append("**Direct Answer:** ").append(answer).append("\n\n");
        }

        JsonNode relatedTopics = root.path("RelatedTopics");
        if (relatedTopics.isArray() && relatedTopics.size() > 0) {
            sb.append("**Related Results:**\n");
            int count = 0;
            for (JsonNode topic : relatedTopics) {
                if (count >= 5) break;
                String text = topic.path("Text").asText("").trim();
                String topicUrl = topic.path("FirstURL").asText("").trim();
                if (!text.isEmpty()) {
                    sb.append("• ").append(text);
                    if (!topicUrl.isEmpty()) sb.append(" → ").append(topicUrl);
                    sb.append("\n");
                    count++;
                }
            }
        }

        if (sb.isEmpty()) {
            String wikiFallback = searchWikipedia(originalQuery);
            if (wikiFallback != null && !wikiFallback.isBlank()) {
                return wikiFallback;
            }
            return String.format(
                "No direct results found on DuckDuckGo or Wikipedia for '%s'. "
                + "Try asking me to open a browser for a broader search.",
                originalQuery);
        }

        return sb.toString().trim();
    }

    private String searchWikipedia(String query) {
        log.info("[WebSearchTool] DuckDuckGo returned no direct answer; falling back to Wikipedia search for: '{}'", query);
        try {
            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
            String url = "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch="
                    + encoded + "&format=json&srlimit=4";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("User-Agent", "NETRA-PersonalAI/1.0")
                    .timeout(Duration.ofSeconds(TIMEOUT_SECONDS))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient().send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return null;
            }

            JsonNode results = objectMapper.readTree(response.body()).path("query").path("search");
            if (!results.isArray() || results.isEmpty()) {
                return null;
            }

            StringBuilder sb = new StringBuilder("**Wikipedia Results:**\n");
            for (JsonNode item : results) {
                String title = item.path("title").asText("").trim();
                String rawSnippet = item.path("snippet").asText("")
                        .replaceAll("<[^>]+>", "")
                        .replace("&quot;", "\"")
                        .replace("&amp;", "&")
                        .replace("&#039;", "'")
                        .trim();
                if (!title.isEmpty()) {
                    sb.append("• **").append(title).append("**: ").append(rawSnippet).append("\n");
                }
            }
            return sb.toString().trim();
        } catch (Exception e) {
            log.warn("[WebSearchTool] Wikipedia fallback failed: {}", e.getMessage());
            return null;
        }
    }
}
