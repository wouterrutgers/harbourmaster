package com.harbourmaster.overlay;

import com.harbourmaster.HarbourmasterConfig;
import com.harbourmaster.HarbourmasterPlugin;
import com.harbourmaster.model.DockGuidance;
import com.harbourmaster.model.HarbourmasterSnapshot;
import com.harbourmaster.model.Port;
import com.harbourmaster.model.RouteEvent;
import com.harbourmaster.model.RouteLeg;
import com.harbourmaster.model.TravelStep;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.util.Locale;
import javax.inject.Inject;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

public final class RouteStatusOverlay extends OverlayPanel {
    private final HarbourmasterPlugin plugin;
    private final HarbourmasterConfig config;

    @Inject
    public RouteStatusOverlay(HarbourmasterPlugin plugin, HarbourmasterConfig config) {
        this.plugin = plugin;
        this.config = config;
        setPosition(OverlayPosition.TOP_LEFT);
        panelComponent.setPreferredSize(new Dimension(245, 0));
    }

    @Override
    public Dimension render(Graphics2D graphics) {
        HarbourmasterSnapshot state = plugin.getSnapshot();
        if (!state.loggedIn || state.boardOpen) {
            return null;
        }
        panelComponent.getChildren().clear();
        DockGuidance guidance = plugin.getDockGuidance();
        // One instruction at a time, so the summon reminder waits for the dock's own steps, such as reading the board.
        // A planned journey already says how to travel.
        Port summonPort = plugin.getSummonPort();
        if (summonPort != null
                && config.showRouteOverlay()
                && (guidance == DockGuidance.NONE || !config.showDockChecklist())
                && (state.currentLeg == null || state.currentLeg.sailingOnly())) {
            title(summonPort.name + " dock", config.activeRouteColor());
            line("Summon your boat here", config.bestOfferColor());
            line("Check your cargo hold first", Color.LIGHT_GRAY);
            return super.render(graphics);
        }
        if (!plugin.isGuidanceActive()) {
            return null;
        }
        if (guidance != DockGuidance.NONE && config.showDockChecklist()) {
            title(state.dock.port == null ? "Task cargo" : state.dock.port.name + " dock", config.activeRouteColor());
            line(guidance.instruction, guidance.unload ? config.unloadColor() : config.loadColor());
            line(guidance.detail, Color.WHITE);
        } else if (config.showRouteOverlay() && state.currentLeg != null && !state.currentLeg.sailingOnly()) {
            int next = state.currentLeg.nextStepIndex();
            TravelStep step = state.currentLeg.steps.get(next);
            title("Travel to " + state.nextPort().name, config.activeRouteColor());
            if (state.dock.port == null
                    && (step.kind == TravelStep.Kind.SUMMON || step.kind == TravelStep.Kind.CHARTER)) {
                line("Go to " + state.currentLeg.from.name + " dock", Color.WHITE);
            }
            line(step.instruction, Color.WHITE);
            if (state.currentLeg.steps.size() > next + 1) {
                line(state.currentLeg.steps.get(next + 1).instruction, Color.WHITE);
            }
            estimatedTravelTime(state.currentLeg);
        } else if (config.showRouteOverlay() && !state.route.stops.isEmpty()) {
            title(
                    state.currentLeg == null ? state.nextPort().name : "Travel to " + state.nextPort().name,
                    config.activeRouteColor());
            for (RouteEvent action : state.route.nextActions()) {
                line(action.description(), Color.WHITE);
            }
            if (state.currentLeg == null) {
                line(
                        state.dock.port == state.nextPort()
                                ? "Complete this stop before sailing"
                                : "Go to " + state.nextPort().name + " dock",
                        Color.WHITE);
            } else {
                estimatedTravelTime(state.currentLeg);
            }
        } else if (config.showRouteOverlay() && plugin.isCalculatingPlan()) {
            title("Updating route", config.activeRouteColor());
            line("Choosing the next courier actions", Color.LIGHT_GRAY);
        } else if (config.showRouteOverlay() && !state.route.available) {
            title("Route unavailable", config.activeRouteColor());
            line(state.route.reason, Color.LIGHT_GRAY);
        } else if (config.showRouteOverlay()
                && state.freeSlots > 0
                && config.huntSoup().isHunting()
                && !config.rankOffers()) {
            title("Soup routing is off", Color.ORANGE);
            line("Turn on Highlight recommended offers", Color.WHITE);
        } else if (config.showRouteOverlay() && state.freeSlots > 0) {
            title("Check a noticeboard", config.activeRouteColor());
            line("Open the board to choose courier tasks", Color.WHITE);
        } else {
            return null;
        }
        return super.render(graphics);
    }

    private void estimatedTravelTime(RouteLeg leg) {
        long seconds = (long) Math.ceil(leg.travelTicks() * 0.6);
        line(
                String.format(Locale.ENGLISH, "Estimated travel: %dm %02ds", seconds / 60, seconds % 60),
                Color.LIGHT_GRAY);
    }

    private void title(String text, Color color) {
        panelComponent
                .getChildren()
                .add(TitleComponent.builder().text(text).color(color).build());
    }

    private void line(String text, Color color) {
        panelComponent
                .getChildren()
                .add(LineComponent.builder().left(text).leftColor(color).build());
    }
}
