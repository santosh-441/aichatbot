package com.chatbot.AI.ChatBot.utils;

public final class VectorFormat {

    private VectorFormat() {}

    /** Format a float[] as a pgvector literal: "[0.1,0.2,0.3]". */
    public static String toVectorLiteral(float[] vec) {
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        for (int i = 0; i < vec.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(vec[i]);
        }
        sb.append(']');
        return sb.toString();
    }
}