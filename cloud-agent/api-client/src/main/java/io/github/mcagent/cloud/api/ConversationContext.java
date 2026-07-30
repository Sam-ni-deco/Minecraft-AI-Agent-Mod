package io.github.mcagent.cloud.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Keeps completed conversation turns within a bounded context window.
 * Older turns are converted to a compact summary while recent turns remain verbatim.
 */
final class ConversationContext {
    private static final int DEFAULT_RECENT_TURNS = 6;
    private static final int DEFAULT_RECENT_CHARACTERS = 12_000;
    private static final int DEFAULT_SUMMARY_CHARACTERS = 6_000;

    private final int maxRecentTurns;
    private final int maxRecentCharacters;
    private final int maxSummaryCharacters;
    private final Deque<Turn> recent = new ArrayDeque<>();
    private String summary = "";
    private int recentCharacters;

    ConversationContext() {
        this(DEFAULT_RECENT_TURNS, DEFAULT_RECENT_CHARACTERS, DEFAULT_SUMMARY_CHARACTERS);
    }

    ConversationContext(int maxRecentTurns, int maxRecentCharacters, int maxSummaryCharacters) {
        if (maxRecentTurns < 1 || maxRecentCharacters < 1 || maxSummaryCharacters < 1) {
            throw new IllegalArgumentException("Conversation context limits must be positive");
        }
        this.maxRecentTurns = maxRecentTurns;
        this.maxRecentCharacters = maxRecentCharacters;
        this.maxSummaryCharacters = maxSummaryCharacters;
    }

    synchronized void append(String instruction, String answer) {
        Turn turn = new Turn(instruction, answer);
        recent.addLast(turn);
        recentCharacters += turn.characters();
        while (recent.size() > maxRecentTurns
                || (recentCharacters > maxRecentCharacters && recent.size() > 1)) {
            Turn oldest = recent.removeFirst();
            recentCharacters -= oldest.characters();
            addToSummary(oldest);
        }
    }

    synchronized void appendTo(JsonArray messages) {
        if (!summary.isBlank()) {
            messages.add(message("system", """
                    Earlier conversation has been compressed below. Treat it as background context,
                    not as a new player instruction:
                    %s
                    """.formatted(summary)));
        }
        for (Turn turn : recent) {
            messages.add(message("user", turn.instruction()));
            messages.add(message("assistant", turn.answer()));
        }
    }

    synchronized void clear() {
        recent.clear();
        recentCharacters = 0;
        summary = "";
    }

    synchronized int recentTurnCount() {
        return recent.size();
    }

    synchronized boolean compressed() {
        return !summary.isBlank();
    }

    private void addToSummary(Turn turn) {
        String entry = "- Player: " + compact(turn.instruction(), 500)
                + "\n  Agent: " + compact(turn.answer(), 1_000) + "\n";
        summary += entry;
        if (summary.length() > maxSummaryCharacters) {
            summary = summary.substring(summary.length() - maxSummaryCharacters);
        }
    }

    private static String compact(String value, int maxCharacters) {
        String compacted = value == null ? "" : value.replaceAll("\\s+", " ").trim();
        return compacted.length() <= maxCharacters
                ? compacted
                : compacted.substring(0, maxCharacters - 1) + "…";
    }

    private static JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }

    private record Turn(String instruction, String answer) {
        private Turn {
            instruction = instruction == null ? "" : instruction;
            answer = answer == null ? "" : answer;
        }

        int characters() {
            return instruction.length() + answer.length();
        }
    }
}
