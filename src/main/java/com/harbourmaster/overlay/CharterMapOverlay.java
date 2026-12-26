package com.harbourmaster.overlay;

import com.harbourmaster.HarbourmasterConfig;
import com.harbourmaster.HarbourmasterPlugin;
import com.harbourmaster.data.CharterMenuSwapper;
import com.harbourmaster.model.Port;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Shape;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Point;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.OverlayUtil;

public final class CharterMapOverlay extends Overlay {
    private final Client client;
    private final HarbourmasterPlugin plugin;
    private final HarbourmasterConfig config;

    @Inject
    public CharterMapOverlay(Client client, HarbourmasterPlugin plugin, HarbourmasterConfig config) {
        this.client = client;
        this.plugin = plugin;
        this.config = config;
        setPosition(OverlayPosition.DYNAMIC);
        setLayer(OverlayLayer.ABOVE_WIDGETS);
        setPriority(PRIORITY_HIGH);
    }

    @Override
    public Dimension render(Graphics2D graphics) {
        if (!config.highlightCharterCrew()) {
            return null;
        }
        Port destination = plugin.getActiveCharterDestination();
        if (destination == null) {
            return null;
        }
        Color color = config.activeRouteColor();
        renderMapPin(graphics, destination, color);
        renderDestinationList(graphics, destination, color);
        return null;
    }

    private void renderMapPin(Graphics2D graphics, Port destination, Color color) {
        Widget container = client.getWidget(InterfaceID.SailingMenu.UNIVERSE);
        if (container == null || container.isHidden()) {
            return;
        }
        Widget match = findMatchingChild(container, destination);
        if (match == null) {
            return;
        }
        Rectangle bounds = match.getBounds();
        if (bounds == null || bounds.width <= 0 || bounds.height <= 0) {
            return;
        }
        Rectangle padded = new Rectangle(bounds.x - 4, bounds.y - 4, bounds.width + 8, bounds.height + 8);
        Graphics2D drawing = (Graphics2D) graphics.create();
        drawing.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 45));
        drawing.fill(padded);
        drawing.setColor(color);
        drawing.setStroke(new BasicStroke(3));
        drawing.draw(padded);
        drawing.setFont(FontManager.getRunescapeSmallFont());
        int textWidth = drawing.getFontMetrics().stringWidth(destination.name);
        OverlayUtil.renderTextLocation(
                drawing, new Point(padded.x + (padded.width - textWidth) / 2, padded.y - 4), destination.name, color);
        drawing.dispose();
    }

    private void renderDestinationList(Graphics2D graphics, Port destination, Color color) {
        Widget list = client.getWidget(InterfaceID.CharteringMenuSide.LIST);
        Widget content = client.getWidget(InterfaceID.CharteringMenuSide.LIST_CONTENT);
        if (list == null || list.isHidden() || content == null || content.isHidden()) {
            return;
        }
        Widget match = findMatchingChild(content, destination);
        if (match == null) {
            return;
        }
        Rectangle listBounds = list.getBounds();
        Rectangle bounds = match.getBounds();
        if (listBounds == null || bounds == null || bounds.width <= 0 || bounds.height <= 0) {
            return;
        }
        Graphics2D drawing = (Graphics2D) graphics.create();
        if (bounds.y + bounds.height <= listBounds.y) {
            drawScrollHint(drawing, listBounds, "^ " + destination.name, true, color);
        } else if (bounds.y >= listBounds.y + listBounds.height) {
            drawScrollHint(drawing, listBounds, "v " + destination.name, false, color);
        } else {
            Shape oldClip = drawing.getClip();
            drawing.setClip(listBounds);
            drawing.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 35));
            drawing.fill(bounds);
            drawing.setColor(color);
            drawing.setStroke(new BasicStroke(2));
            drawing.draw(bounds);
            drawing.setClip(oldClip);
        }
        drawing.dispose();
    }

    private static void drawScrollHint(
            Graphics2D drawing, Rectangle listBounds, String label, boolean top, Color color) {
        drawing.setFont(FontManager.getRunescapeSmallFont());
        int textWidth = drawing.getFontMetrics().stringWidth(label);
        int x = listBounds.x + (listBounds.width - textWidth) / 2;
        int y = top ? listBounds.y + 13 : listBounds.y + listBounds.height - 4;
        OverlayUtil.renderTextLocation(drawing, new Point(x, y), label, color);
    }

    private static Widget findMatchingChild(Widget root, Port destination) {
        Widget match = searchArray(root.getDynamicChildren(), destination);
        if (match != null) {
            return match;
        }
        match = searchArray(root.getStaticChildren(), destination);
        if (match != null) {
            return match;
        }
        return searchArray(root.getNestedChildren(), destination);
    }

    private static Widget searchArray(Widget[] children, Port destination) {
        if (children == null) {
            return null;
        }
        for (Widget child : children) {
            if (child == null || child.isHidden()) {
                continue;
            }
            if (matchesWidget(child, destination)) {
                return child;
            }
            Widget nested = findMatchingChild(child, destination);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    private static boolean matchesWidget(Widget widget, Port destination) {
        if (CharterMenuSwapper.matchesCharterWidgetText(widget.getText(), destination)
                || CharterMenuSwapper.matchesCharterWidgetText(widget.getName(), destination)) {
            return true;
        }
        String[] actions = widget.getActions();
        if (actions != null) {
            for (String action : actions) {
                if (CharterMenuSwapper.matchesCharterWidgetText(action, destination)) {
                    return true;
                }
            }
        }
        return false;
    }
}
