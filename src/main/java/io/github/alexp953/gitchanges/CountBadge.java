package io.github.alexp953.gitchanges;

import com.intellij.openapi.util.ScalableIcon;
import com.intellij.ui.JBColor;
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
    private static final JBColor BACKGROUND = new JBColor(0x245DC1, 0x3163B8);
    private final String text;
    private final float scale;

    CountBadge(int count) {
        this(Integer.toString(count), 1f);
    }

    private CountBadge(String text, float scale) {
        this.text = text;
        this.scale = scale;
    }

    @Override
    public float getScale() {
        return scale;
    }

    @Override
    public @NotNull Icon scale(float scaleFactor) {
        return new CountBadge(text, scaleFactor);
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
            g.setColor(BACKGROUND);
            g.fillRoundRect(x + (size - width) / 2, y + (size - height) / 2, width, height, height, height);
            g.setColor(Color.WHITE);
            g.setFont(font);
            g.drawString(text, x + (size - metrics.stringWidth(text)) / 2,
                    y + (size + metrics.getAscent() - metrics.getDescent()) / 2);
        } finally {
            g.dispose();
        }
    }
}
