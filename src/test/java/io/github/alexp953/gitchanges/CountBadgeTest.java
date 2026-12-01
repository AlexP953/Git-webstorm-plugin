package io.github.alexp953.gitchanges;

import com.intellij.util.ui.JBUI;
import org.junit.Test;

import javax.swing.Icon;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;

public class CountBadgeTest {
    @Test
    public void paintsRedAtTheDefaultSize() {
        var badge = new CountBadge(8);
        assertEquals(JBUI.scale(20), badge.getIconWidth());
        assertEquals(JBUI.scale(20), badge.getIconHeight());
        var image = paint(badge);
        assertEquals(0xFFB3261E, image.getRGB(image.getWidth() / 2, image.getHeight() / 5));
    }

    private static BufferedImage paint(Icon badge) {
        var image = new BufferedImage(badge.getIconWidth(), badge.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            badge.paintIcon(null, graphics, 0, 0);
        } finally {
            graphics.dispose();
        }
        return image;
    }
}
