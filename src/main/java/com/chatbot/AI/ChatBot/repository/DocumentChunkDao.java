package com.chatbot.AI.ChatBot.repository;

import com.chatbot.AI.ChatBot.dto.RetrievedChunk;
import com.chatbot.AI.ChatBot.utils.VectorFormat;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class DocumentChunkDao {

    private final NamedParameterJdbcTemplate jdbc;

    public DocumentChunkDao(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID documentId, UUID userId, int chunkIndex,
                       String content, float[] embedding) {
        String sql = """
            INSERT INTO document_chunks (id, document_id, user_id, chunk_index, content, embedding, created_at)
            VALUES (gen_random_uuid(), :docId, :userId, :idx, :content, CAST(:embedding AS vector), NOW())
            """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("docId", documentId)
                .addValue("userId", userId)
                .addValue("idx", chunkIndex)
                .addValue("content", content)
                .addValue("embedding", VectorFormat.toVectorLiteral(embedding));
        jdbc.update(sql, params);
    }

    /**
     * Vector search: find the top-K chunks closest in meaning to the query vector,
     * scoped to one user's documents.
     * Uses pgvector's cosine distance operator <=>
     */
    public List<RetrievedChunk> findSimilar(UUID userId, float[] queryEmbedding, int topK) {
        String sql = """
            SELECT dc.id AS chunk_id,
                   dc.document_id,
                   d.filename,
                   dc.chunk_index,
                   dc.content,
                   (dc.embedding <=> CAST(:q AS vector)) AS distance
            FROM document_chunks dc
            JOIN documents d ON d.id = dc.document_id
            WHERE dc.user_id = :userId
            ORDER BY dc.embedding <=> CAST(:q AS vector)
            LIMIT :topK
            """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("q", VectorFormat.toVectorLiteral(queryEmbedding))
                .addValue("topK", topK);

        return jdbc.query(sql, params, (rs, rowNum) -> new RetrievedChunk(
                (UUID) rs.getObject("chunk_id"),
                (UUID) rs.getObject("document_id"),
                rs.getString("filename"),
                rs.getInt("chunk_index"),
                rs.getString("content"),
                rs.getDouble("distance")
        ));
    }

    public int deleteByDocument(UUID documentId) {
        return jdbc.update(
                "DELETE FROM document_chunks WHERE document_id = :docId",
                new MapSqlParameterSource("docId", documentId));
    }

    public int countByDocument(UUID documentId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM document_chunks WHERE document_id = :docId",
                new MapSqlParameterSource("docId", documentId),
                Integer.class);
        return n == null ? 0 : n;
    }
}