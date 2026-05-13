package com.chatbot.AI.ChatBot.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class TextChunker {

    private final int chunkSize;
    private final int overlap;
    private final int maxChunks;

    public TextChunker(
            @Value("${rag.chunk-size}") int chunkSize,
            @Value("${rag.chunk-overlap}") int overlap,
            @Value("${rag.max-chunks-per-document}") int maxChunks) {
        this.chunkSize = chunkSize;
        this.overlap = overlap;
        this.maxChunks = maxChunks;
    }

    public List<String> chunk(String text) {
        if (text == null) return List.of();

        // Normalize whitespace: collapse runs of spaces/newlines but preserve paragraph breaks
        String normalized = text
                .replace("\r\n", "\n")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\n{3,}", "\n\n")
                .trim();

        if (normalized.isEmpty()) return List.of();

        List<String> chunks = new ArrayList<>();
        int cursor = 0;
        int len = normalized.length();

        while (cursor < len && chunks.size() < maxChunks) {
            int end = Math.min(cursor + chunkSize, len);

            // Try to land on a natural boundary: paragraph break, sentence end, or space
            if (end < len) {
                end = findCutPoint(normalized, cursor, end);
            }

            String chunk = normalized.substring(cursor, end).trim();
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
            }

            if (end >= len) break;

            // Move cursor forward by (chunkSize - overlap) for sliding-window context preservation
            cursor = Math.max(end - overlap, cursor + 1);
        }

        return chunks;
    }

    /**
     * Find the best place to cut so chunks don't end mid-word or mid-sentence.
     * Looks backward from `idealEnd` for a paragraph break, then sentence, then word.
     */
    private int findCutPoint(String text, int start, int idealEnd) {
        // Look back up to 200 chars for a paragraph break
        int searchFloor = Math.max(start + (chunkSize / 2), idealEnd - 200);

        int paraBreak = text.lastIndexOf("\n\n", idealEnd);
        if (paraBreak >= searchFloor) return paraBreak + 2;

        int sentenceEnd = lastIndexOfAny(text, new char[]{'.', '!', '?'}, idealEnd);
        if (sentenceEnd >= searchFloor) return sentenceEnd + 1;

        int space = text.lastIndexOf(' ', idealEnd);
        if (space >= searchFloor) return space + 1;

        // No good boundary; cut at idealEnd
        return idealEnd;
    }

    private int lastIndexOfAny(String text, char[] chars, int fromIndex) {
        int best = -1;
        for (char c : chars) {
            int idx = text.lastIndexOf(c, fromIndex);
            if (idx > best) best = idx;
        }
        return best;
    }
}