package io.github.alexp953.gitchanges;

import com.intellij.util.ui.JBUI;
import org.junit.Test;

import javax.swing.Icon;
import java.awt.Color;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CountBadgeTest {
    @Test
    public void paintsRedAtTheDefaultSize() {
        var badge = new CountBadge(8);
        assertEquals(JBUI.scale(20), badge.getIconWidth());
        assertEquals(JBUI.scale(20), badge.getIconHeight());
        var image = paint(badge);
        assertEquals(0xFFB3261E, image.getRGB(image.getWidth() / 2, image.getHeight() / 5));
    }

    @Test
    public void paintsContrastingTextWithTheSelectedBackground() {
        assertColors(new Color(0xE8DCA8), Color.BLACK);
        assertColors(new Color(0x1B365D), Color.WHITE);
    }

    private static void assertColors(Color background, Color foreground) {
        var badge = new CountBadge(8, background);
        var image = paint(badge.scale(2f));
        assertEquals(JBUI.scale(20) * 2, image.getWidth());
        assertEquals(background.getRGB(), image.getRGB(image.getWidth() / 2, image.getHeight() / 5));
        boolean found = false;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                found |= image.getRGB(x, y) == foreground.getRGB();
            }
        }
        assertTrue("The badge should paint the contrasting number", found);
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
