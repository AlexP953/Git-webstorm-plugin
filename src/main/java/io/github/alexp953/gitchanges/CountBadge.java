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

final class CountBadge implements ScalableIcon {
    private final String text;
    private final Color background;
    private final Color foreground;
    private final float scale;

    CountBadge(int count) {
        this(count, BadgeSettings.DEFAULT_BACKGROUND);
    }

    CountBadge(int count, Color background) {
        this(Integer.toString(count), background, contrastingText(background), 1f);
    }

    private CountBadge(String text, Color background, Color foreground, float scale) {
        this.text = text;
        this.background = background;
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
        return new CountBadge(text, background, foreground, scaleFactor);
    }

    @Override
    public int getIconWidth() {
        return Math.round(JBUI.scale(20) * scale);
    }

    @Override
    public int getIconHeight() {
        return getIconWidth();
    }

    @Override
    public void paintIcon(Component component, Graphics graphics, int x, int y) {
        var g = (Graphics2D) graphics.create();
        try {
            int size = getIconWidth();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            var font = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(size * 0.62f);
            var metrics = g.getFontMetrics(font);
            if (metrics.stringWidth(text) > size - 3) {
                font = font.deriveFont(font.getSize2D() * (size - 3) / metrics.stringWidth(text));
                metrics = g.getFontMetrics(font);
            }
            int width = Math.min(size, Math.max(size * 4 / 5, metrics.stringWidth(text) + 4));
            int height = size * 4 / 5;
            g.setColor(background);
            g.fillRoundRect(x + (size - width) / 2, y + (size - height) / 2, width, height, height, height);
            g.setColor(foreground);
            g.setFont(font);
            g.drawString(text, x + (size - metrics.stringWidth(text)) / 2,
                    y + (size + metrics.getAscent() - metrics.getDescent()) / 2);
        } finally {
            g.dispose();
        }
    }
}
