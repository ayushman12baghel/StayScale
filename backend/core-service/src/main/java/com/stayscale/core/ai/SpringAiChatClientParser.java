package com.stayscale.core.ai;

import com.stayscale.core.dto.ai.ParsedSearchFilters;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Executes Spring AI {@link ChatClient} paired with {@link StayScaleSearchTools} ({@code @Tool})
 * against either local Ollama (RTX 3050 GPU) or Google Gemini, safely extracting structured
 * parameters from tool invocations or direct JSON fallback content.
 */
@Component
public class SpringAiChatClientParser implements NaturalQueryParser {

    private final ObjectProvider<OllamaChatModel> ollamaProvider;
    private final ObjectProvider<GoogleGenAiChatModel> geminiProvider;
    private final SearchFilterSanitizer sanitizer;
    private final ObjectMapper objectMapper;
    private final String configuredProvider;
    private final String ollamaModel;
    private final String geminiModel;

    public SpringAiChatClientParser(
            ObjectProvider<OllamaChatModel> ollamaProvider,
            ObjectProvider<GoogleGenAiChatModel> geminiProvider,
            SearchFilterSanitizer sanitizer,
            ObjectMapper objectMapper,
            @Value("${stayscale.ai.provider:ollama}") String configuredProvider,
            @Value("${spring.ai.ollama.chat.options.model:qwen2.5:3b}") String ollamaModel,
            @Value("${spring.ai.google.genai.chat.options.model:gemini-2.5-flash}") String geminiModel
    ) {
        this.ollamaProvider = ollamaProvider;
        this.geminiProvider = geminiProvider;
        this.sanitizer = sanitizer;
        this.objectMapper = objectMapper;
        this.configuredProvider = configuredProvider;
        this.ollamaModel = ollamaModel;
        this.geminiModel = geminiModel;
    }

    @Override
    public ParseOutcome parse(String query, LocalDate today) {
        SelectedModel selected = resolveActiveModel();
        if (selected == null) {
            throw new IllegalStateException("No Spring AI ChatModel bean active for provider '" + configuredProvider + "'");
        }

        StayScaleSearchTools captureTool = new StayScaleSearchTools(today, sanitizer, objectMapper);
        String systemPrompt = """
                You are StayScale's travel search assistant.
                Today's ISO date is %s.
                Convert the user's natural language stay request into filters by calling tool applyHotelSearchFilters.
                Rules:
                - Supported cities: Goa, Mumbai, Bengaluru, Jaipur, Udaipur, Manali, Kochi, Bangkok.
                - Supported amenities: Free WiFi, Pool, Beachfront, Spa, Breakfast Included, Gym, Airport Shuttle, Mountain View.
                - All dates must be >= today (%s) in YYYY-MM-DD format; checkOutIso > checkInIso.
                - maxPriceInr is nightly budget in Indian Rupees (INR), e.g., 6500 for ₹6,500.
                - Call applyHotelSearchFilters cleanly with the matching fields.
                """.formatted(today, today);

        String rawContent = ChatClient.create(selected.model())
                .prompt()
                .system(systemPrompt)
                .user(query)
                .tools(captureTool)
                .call()
                .content();

        ParsedSearchFilters captured = captureTool.getCapturedFilters();
        if (captured == null) {
            captured = tryExtractJsonFilters(rawContent, today);
        }
        if (captured == null) {
            throw new IllegalStateException("Model did not invoke applyHotelSearchFilters or return parseable JSON");
        }

        return new ParseOutcome(captured, selected.providerLabel(), selected.modelName(), false);
    }

    public boolean hasActiveChatModel() {
        return resolveActiveModel() != null;
    }

    public String getActiveModelLabel() {
        SelectedModel m = resolveActiveModel();
        return m != null ? m.modelName() : "none";
    }

    public String getConfiguredProvider() {
        return configuredProvider;
    }

    private SelectedModel resolveActiveModel() {
        String pref = configuredProvider == null ? "ollama" : configuredProvider.trim().toLowerCase(Locale.ROOT);
        if ("deterministic".equals(pref)) {
            return null;
        }
        if ("gemini".equals(pref) || "google-genai".equals(pref)) {
            GoogleGenAiChatModel gemini = geminiProvider.getIfAvailable();
            if (gemini != null) {
                return new SelectedModel(gemini, "gemini-tool", geminiModel);
            }
        }
        OllamaChatModel ollama = ollamaProvider.getIfAvailable();
        if (ollama != null) {
            return new SelectedModel(ollama, "ollama-tool", ollamaModel);
        }
        GoogleGenAiChatModel fallbackGemini = geminiProvider.getIfAvailable();
        if (fallbackGemini != null) {
            return new SelectedModel(fallbackGemini, "gemini-tool", geminiModel);
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private ParsedSearchFilters tryExtractJsonFilters(String rawContent, LocalDate today) {
        if (rawContent == null || rawContent.isBlank()) {
            return null;
        }
        int start = rawContent.indexOf('{');
        int end = rawContent.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            Map<String, Object> map = objectMapper.readValue(rawContent.substring(start, end + 1), Map.class);
            String city = stringVal(map.get("city"));
            String keyword = stringVal(map.getOrDefault("keyword", map.get("query")));
            LocalDate ci = parseDate(stringVal(map.getOrDefault("checkIn", map.get("checkInIso"))));
            LocalDate co = parseDate(stringVal(map.getOrDefault("checkOut", map.get("checkOutIso"))));
            Integer guests = intVal(map.get("guests"));
            Integer rooms = intVal(map.get("rooms"));
            Long maxPriceInr = longVal(map.get("maxPriceInr"));
            if (maxPriceInr == null) {
                Long minor = longVal(map.get("maxPriceMinor"));
                if (minor != null) maxPriceInr = minor / 100L;
            }
            Double minRating = doubleVal(map.get("minRating"));
            Integer minStars = intVal(map.get("minStars"));
            List<String> amenities = map.get("amenities") instanceof List<?> list
                    ? list.stream().map(Object::toString).toList()
                    : List.of();
            String sort = stringVal(map.get("sort"));

            return sanitizer.sanitize(
                    city, keyword, ci, co, guests, rooms,
                    maxPriceInr, minRating, minStars, amenities, sort, today
            );
        } catch (Exception ex) {
            return null;
        }
    }

    private String stringVal(Object v) {
        return v == null ? null : v.toString();
    }

    private LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDate.parse(s.trim()); } catch (Exception ex) { return null; }
    }

    private Integer intVal(Object v) {
        return v instanceof Number n ? n.intValue() : null;
    }

    private Long longVal(Object v) {
        return v instanceof Number n ? n.longValue() : null;
    }

    private Double doubleVal(Object v) {
        return v instanceof Number n ? n.doubleValue() : null;
    }

    private record SelectedModel(ChatModel model, String providerLabel, String modelName) {}
}
