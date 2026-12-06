package com.nexusflow.platform.ai.retrieval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelRequest;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelResponse;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Component
public class InMemoryCosineRunbookRetriever {

    public record RunbookChunk(String docKey, String category, String chunkText, double[] embedding) {}
    public record ScoredRunbookChunk(String docKey, String category, String chunkText, double score) {}

    private final JdbcTemplate aiReadOnlyJdbcTemplate;
    private final BedrockRuntimeClient bedrockRuntimeClient;
    private final ObjectMapper objectMapper;
    private final String embedModelId;

    public InMemoryCosineRunbookRetriever(
            @Qualifier("aiReadOnlyJdbcTemplate") JdbcTemplate aiReadOnlyJdbcTemplate,
            BedrockRuntimeClient bedrockRuntimeClient,
            ObjectMapper objectMapper,
            @Value("${nexusflow.aws.bedrock.embed-model-id:amazon.titan-embed-text-v2:0}") String embedModelId) {
        this.aiReadOnlyJdbcTemplate = aiReadOnlyJdbcTemplate;
        this.bedrockRuntimeClient = bedrockRuntimeClient;
        this.objectMapper = objectMapper;
        this.embedModelId = embedModelId;
    }

    public List<ScoredRunbookChunk> retrieveTopK(String queryText, int topK) {
        List<RunbookChunk> chunks = loadAllChunks();
        if (chunks.isEmpty() || topK <= 0) {
            return List.of();
        }

        double[] queryVector = embedQueryOrNull(queryText);
        if (queryVector == null) {
            return chunks.stream()
                    .map(c -> new ScoredRunbookChunk(c.docKey(), c.category(), c.chunkText(),
                            lexicalScore(queryText, c.chunkText())))
                    .sorted(Comparator.comparingDouble(ScoredRunbookChunk::score).reversed())
                    .limit(topK)
                    .toList();
        }

        return chunks.stream()
                .map(c -> new ScoredRunbookChunk(c.docKey(), c.category(), c.chunkText(),
                        cosineSimilarity(queryVector, c.embedding())))
                .sorted(Comparator.comparingDouble(ScoredRunbookChunk::score).reversed())
                .limit(topK)
                .toList();
    }

    public List<RunbookChunk> loadAllChunks() {
        return aiReadOnlyJdbcTemplate.query("""
                SELECT doc_key, category, chunk_text, embedding_json
                FROM ai_runbook_embeddings
                ORDER BY id ASC
                """,
                (rs, rn) -> new RunbookChunk(
                        rs.getString("doc_key"),
                        rs.getString("category"),
                        rs.getString("chunk_text"),
                        parseVector(rs.getString("embedding_json"))));
    }

    private double[] embedQueryOrNull(String queryText) {
        try {
            String body = objectMapper.writeValueAsString(Map.of("inputText", queryText));
            InvokeModelResponse response = bedrockRuntimeClient.invokeModel(InvokeModelRequest.builder()
                    .modelId(embedModelId)
                    .contentType("application/json")
                    .accept("application/json")
                    .body(SdkBytes.fromString(body, StandardCharsets.UTF_8))
                    .build());
            if (response == null || response.body() == null) {
                return null;
            }
            JsonNode root = objectMapper.readTree(response.body().asUtf8String());
            JsonNode embNode = root.get("embedding");
            if (embNode == null || !embNode.isArray()) {
                return null;
            }
            double[] vec = new double[embNode.size()];
            for (int i = 0; i < embNode.size(); i++) {
                vec[i] = embNode.get(i).asDouble();
            }
            return vec;
        } catch (Exception ex) {
            return null;
        }
    }

    private double[] parseVector(String json) {
        try {
            JsonNode arr = objectMapper.readTree(json);
            double[] vec = new double[arr.size()];
            for (int i = 0; i < arr.size(); i++) {
                vec[i] = arr.get(i).asDouble();
            }
            return vec;
        } catch (Exception ex) {
            return new double[0];
        }
    }

    public static double cosineSimilarity(double[] a, double[] b) {
        if (a.length == 0 || a.length != b.length) {
            return 0.0;
        }
        double dot = 0.0;
        double normA = 0.0;
        double normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        double denom = Math.sqrt(normA) * Math.sqrt(normB);
        return denom == 0.0 ? 0.0 : dot / denom;
    }

    private double lexicalScore(String query, String chunk) {
        String lowerChunk = chunk.toLowerCase();
        double score = 0.0;
        for (String token : query.toLowerCase().split("\\W+")) {
            if (token.length() > 2 && lowerChunk.contains(token)) {
                score += 1.0;
            }
        }
        return score;
    }
}
