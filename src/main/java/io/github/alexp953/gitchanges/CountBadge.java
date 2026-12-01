package io.github.alexp953.gitchanges;

import com.intellij.openapi.util.ScalableIcon;
import com.intellij.ui.ColorUtil;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.Icon;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.util.Map;

final class CountBadge implements ScalableIcon {
    private static final Font NUMBER_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 1)
            .deriveFont(Map.of(TextAttribute.TRACKING, 0.12f));

    private final String text;
    private final BadgeSettings.Appearance appearance;
    private final Color foreground;
    private final float scale;

    CountBadge(int count, BadgeSettings.Appearance appearance) {
        this(Integer.toString(count), appearance, contrastingText(appearance.background()), 1f);
    }

    private CountBadge(String text, BadgeSettings.Appearance appearance, Color foreground, float scale) {
        this.text = text;
        this.appearance = appearance;
        this.foreground = foreground;
        this.scale = scale;
    }

    private static Color contrastingText(Color background) {
        return ColorUtil.calculateContrastRatio(background, Color.BLACK) >=
                ColorUtil.calculateContrastRatio(background, Color.WHITE) ? Color.BLACK : Color.WHITE;
    }

    @Override
    public float getScale() {
        return scale;
    }

    @Override
    public @NotNull Icon scale(float scaleFactor) {
        return new CountBadge(text, appearance, foreground, scaleFactor);
    }

    @Override
    public int getIconWidth() {
        return Math.round(JBUI.scale(BadgeSettings.Size.NORMAL.units) * scale);
    }

    @Override
    public int getIconHeight() {
        return getIconWidth();
    }

    @Override
    public void paintIcon(Component component, Graphics graphics, int x, int y) {
        var g = (Graphics2D) graphics.create();
        try {
            // The tool window stripe scales the icon to a standard width. Size the drawing within it.
            int canvas = getIconWidth();
            int size = Math.round(canvas * (float) appearance.size().units / BadgeSettings.Size.NORMAL.units);
            int height = Math.min(canvas, size * 4 / 5);
            if (height == 0) {
                return;
            }

            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            var font = NUMBER_FONT.deriveFont(size * 0.62f);
            var glyphs = new TextLayout(text, font, g.getFontRenderContext()).getOutline(null);
            var ink = glyphs.getBounds2D();

            // Keep the text in the center of the capsule, clear of the rounded ends.
            double inset = canvas * 0.13;
            double fit = Math.min(1, Math.min((canvas - 2 * inset) / ink.getWidth(),
                    height * 0.6 / ink.getHeight()));
            int width = Math.min(canvas, Math.max(height, (int) Math.ceil(ink.getWidth() * fit + 2 * inset)));
            int left = x + (canvas - width) / 2;
            int top = y + (canvas - height) / 2;
            g.setColor(appearance.background());
            g.fillRoundRect(left, top, width, height, height, height);

            g.setColor(foreground);
            g.translate(x + canvas / 2.0, y + canvas / 2.0);
            g.scale(fit, fit);
            g.translate(-ink.getCenterX(), -ink.getCenterY());
            g.fill(glyphs);
        } finally {
            g.dispose();
        }
    }
}
