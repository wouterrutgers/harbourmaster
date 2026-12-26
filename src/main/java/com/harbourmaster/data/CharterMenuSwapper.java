package com.harbourmaster.data;

import com.harbourmaster.model.Port;
import com.harbourmaster.model.TravelStep;
import java.util.Arrays;
import java.util.Locale;
import net.runelite.client.util.Text;

public final class CharterMenuSwapper {
    private static final String CHARTER_PREFIX = "charter to ";
    private static final String TRADER_CREWMEMBER = "trader crewmember";

    private CharterMenuSwapper() {}

    public static Port targetPort(TravelStep step) {
        if (step == null || step.kind != TravelStep.Kind.CHARTER || step.instruction == null) {
            return null;
        }
        String instruction = step.instruction.trim();
        if (!instruction.toLowerCase(Locale.ENGLISH).startsWith(CHARTER_PREFIX)) {
            return null;
        }
        String name = normalizePortName(instruction.substring(CHARTER_PREFIX.length()));
        for (Port port : Port.values()) {
            if (normalizePortName(port.name).equals(name)) {
                return port;
            }
        }
        return null;
    }

    public static boolean isTraderCrewmember(String rawTarget) {
        if (rawTarget == null) {
            return false;
        }
        String stripped = Text.removeTags(rawTarget).trim().toLowerCase(Locale.ENGLISH);
        return stripped.equals(TRADER_CREWMEMBER) || stripped.startsWith(TRADER_CREWMEMBER + " ");
    }

    public static boolean matchesCharterDestination(String rawOption, Port destination) {
        if (rawOption == null || destination == null) {
            return false;
        }
        String stripped = Text.removeTags(rawOption).trim().toLowerCase(Locale.ENGLISH);
        if (!stripped.startsWith(CHARTER_PREFIX)) {
            return false;
        }
        return normalizePortName(stripped.substring(CHARTER_PREFIX.length()))
                .equals(normalizePortName(destination.name));
    }

    public static boolean isGenericCharterOption(String rawOption) {
        if (rawOption == null) {
            return false;
        }
        return Text.removeTags(rawOption).trim().equalsIgnoreCase("charter");
    }

    // Matches charter map pin names/actions or destination list rows like "1: Brimhaven" or "D: Civitas illa Fortis".
    public static boolean matchesCharterWidgetText(String rawText, Port destination) {
        if (rawText == null || destination == null) {
            return false;
        }
        String stripped = Text.removeTags(rawText).trim();
        if (stripped.isEmpty()) {
            return false;
        }
        if (stripped.length() > 2 && stripped.charAt(1) == ':') {
            stripped = stripped.substring(2).trim();
        }
        String lower = stripped.toLowerCase(Locale.ENGLISH);
        if (lower.startsWith(CHARTER_PREFIX)) {
            stripped = stripped.substring(CHARTER_PREFIX.length()).trim();
        }
        return normalizePortName(stripped).equals(normalizePortName(destination.name));
    }

    // Prioritises a matching "Charter to <port>" option over generic "Charter".
    public static int selectSwapIndex(String[] options, String[] targets, Port destination) {
        if (options == null || targets == null || destination == null || options.length != targets.length) {
            return -1;
        }
        int genericCharterIndex = -1;
        for (int index = options.length - 1; index >= 0; index--) {
            if (!isTraderCrewmember(targets[index])) {
                continue;
            }
            if (matchesCharterDestination(options[index], destination)) {
                return index;
            }
            if (genericCharterIndex < 0 && isGenericCharterOption(options[index])) {
                genericCharterIndex = index;
            }
        }
        return genericCharterIndex;
    }

    /** Moves the element at {@code index} to the last slot (left-click in RuneLite's menu array). */
    public static <T> T[] promoteToTop(T[] entries, int index) {
        if (entries == null || index < 0 || index >= entries.length - 1) {
            return entries;
        }
        T[] reordered = Arrays.copyOf(entries, entries.length);
        T selected = reordered[index];
        System.arraycopy(reordered, index + 1, reordered, index, reordered.length - 1 - index);
        reordered[reordered.length - 1] = selected;
        return reordered;
    }

    static String normalizePortName(String raw) {
        String normalized = raw.trim().toLowerCase(Locale.ENGLISH).replaceAll("[’'`]", "");
        if (normalized.startsWith("the ")) {
            normalized = normalized.substring(4);
        }
        return normalized.replaceAll("\\s+", " ");
    }
}
