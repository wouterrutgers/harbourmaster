package com.harbourmaster.data;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.harbourmaster.model.Port;
import com.harbourmaster.model.RouteLeg;
import com.harbourmaster.model.TravelStep;
import java.util.List;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

public class CharterMenuSwapperTest {
    @Test
    public void parsesCharterTargetPort() {
        TravelStep step = new TravelStep(TravelStep.Kind.CHARTER, "Charter to Aldarin", 10, List.of());
        assertEquals(Port.ALDARIN, CharterMenuSwapper.targetPort(step));

        TravelStep pandemonium = new TravelStep(TravelStep.Kind.CHARTER, "Charter to The Pandemonium", 10, List.of());
        assertEquals(Port.PANDEMONIUM, CharterMenuSwapper.targetPort(pandemonium));

        TravelStep sail = new TravelStep(TravelStep.Kind.SAIL, "Sail to Aldarin", 10, List.of());
        assertNull(CharterMenuSwapper.targetPort(sail));
    }

    @Test
    public void matchesTraderCrewmemberWithTags() {
        assertTrue(CharterMenuSwapper.isTraderCrewmember("<col=ffff00>Trader Crewmember</col>"));
        assertTrue(CharterMenuSwapper.isTraderCrewmember("Trader Crewmember"));
        assertFalse(CharterMenuSwapper.isTraderCrewmember("Port Master"));
        assertFalse(CharterMenuSwapper.isTraderCrewmember(null));
    }

    @Test
    public void prioritizesMatchingCharterToDestinationOverGenericCharter() {
        String[] options = {"Trade", "Charter", "Charter to Aldarin", "Talk-to"};
        String[] targets = {"Trader Crewmember", "Trader Crewmember", "Trader Crewmember", "Trader Crewmember"};
        assertEquals(2, CharterMenuSwapper.selectSwapIndex(options, targets, Port.ALDARIN));
    }

    @Test
    public void fallsBackToGenericCharterWhenDirectOptionDoesNotMatchStep() {
        String[] options = {"Trade", "Charter", "Charter to Brimhaven", "Talk-to"};
        String[] targets = {"Trader Crewmember", "Trader Crewmember", "Trader Crewmember", "Trader Crewmember"};
        assertEquals(1, CharterMenuSwapper.selectSwapIndex(options, targets, Port.ALDARIN));
    }

    @Test
    public void matchesPandemoniumWithOrWithoutLeadingThe() {
        assertTrue(CharterMenuSwapper.matchesCharterDestination("Charter to Pandemonium", Port.PANDEMONIUM));
        assertTrue(CharterMenuSwapper.matchesCharterDestination("Charter to The Pandemonium", Port.PANDEMONIUM));
    }

    @Test
    public void ignoresNonTraderCrewmemberEntries() {
        String[] options = {"Charter to Aldarin", "Charter"};
        String[] targets = {"Shopkeeper", "Shopkeeper"};
        assertEquals(-1, CharterMenuSwapper.selectSwapIndex(options, targets, Port.ALDARIN));
    }

    @Test
    public void promotesSelectedEntryToLastSlotPreservingOrder() {
        String[] entries = {"Cancel", "Examine", "Charter", "Charter to Aldarin", "Talk-to"};
        String[] reordered = CharterMenuSwapper.promoteToTop(entries, 3);
        assertArrayEquals(new String[] {"Cancel", "Examine", "Charter", "Talk-to", "Charter to Aldarin"}, reordered);
    }

    @Test
    public void matchesCharterMapAndListWidgetLabels() {
        assertTrue(CharterMenuSwapper.matchesCharterWidgetText("1: Brimhaven", Port.BRIMHAVEN));
        assertTrue(CharterMenuSwapper.matchesCharterWidgetText(
                "<col=ff9040>D: Civitas illa Fortis</col>", Port.CIVITAS_ILLA_FORTIS));
        assertTrue(CharterMenuSwapper.matchesCharterWidgetText("Charter to Land's End", Port.LANDS_END));
        assertTrue(CharterMenuSwapper.matchesCharterWidgetText("The Pandemonium", Port.PANDEMONIUM));
        assertTrue(CharterMenuSwapper.matchesCharterWidgetText("Pandemonium", Port.PANDEMONIUM));
        assertFalse(CharterMenuSwapper.matchesCharterWidgetText("2: Catherby", Port.BRIMHAVEN));
    }

    @Test
    public void routeLegNextStepSkipsSinglePointSailPrefix() {
        TravelStep trivialSail =
                new TravelStep(TravelStep.Kind.SAIL, "Sail", 0, List.of(new WorldPoint(3000, 3000, 0)));
        TravelStep charter = new TravelStep(TravelStep.Kind.CHARTER, "Charter to Civitas illa Fortis", 10, List.of());
        RouteLeg leg =
                new RouteLeg(Port.PORT_SARIM, Port.CIVITAS_ILLA_FORTIS, 0, List.of(), List.of(trivialSail, charter));
        assertEquals(1, leg.nextStepIndex());
        assertEquals(Port.CIVITAS_ILLA_FORTIS, CharterMenuSwapper.targetPort(leg.nextStep()));
    }
}
