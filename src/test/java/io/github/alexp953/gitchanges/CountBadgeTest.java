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
        var badge = new CountBadge(8, new BadgeSettings().appearance());
        assertEquals(JBUI.scale(20), badge.getIconWidth());
        assertEquals(JBUI.scale(20), badge.getIconHeight());
        var image = paint(badge);
        var normal = new CountBadge(8, new BadgeSettings.Appearance(new Color(0xB3261E), BadgeSettings.Size.NORMAL));
        assertEquals(paintedHeight(paint(normal)), paintedHeight(image));
        assertEquals(0xFFB3261E, image.getRGB(image.getWidth() / 2, image.getHeight() / 5));
    }

    @Test
    public void paintsContrastingTextWithTheSelectedBackground() {
        assertColors(new Color(0xE8DCA8), Color.BLACK);
        assertColors(new Color(0x1B365D), Color.WHITE);
    }

    private static void assertColors(Color background, Color foreground) {
        var badge = new CountBadge(8, new BadgeSettings.Appearance(background, BadgeSettings.Size.NORMAL));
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

    @Test
    public void changesThePaintedSizeEvenWhenTheStripeUsesTheSameIconWidth() {
        var background = new Color(0xE8DCA8);
        for (int count : new int[]{8, 88, 888}) {
            for (float scale : new float[]{1f, 1.5f}) {
                var small = paint(new CountBadge(count, new BadgeSettings.Appearance(
                        background, BadgeSettings.Size.SMALL)).scale(scale));
                var normal = paint(new CountBadge(count, new BadgeSettings.Appearance(
                        background, BadgeSettings.Size.NORMAL)).scale(scale));
                var large = paint(new CountBadge(count, new BadgeSettings.Appearance(
                        background, BadgeSettings.Size.LARGE)).scale(scale));
                assertEquals(small.getWidth(), large.getWidth());
                assertTrue(paintedHeight(small) < paintedHeight(normal));
                assertTrue(paintedHeight(normal) < paintedHeight(large));
                int digits = Integer.toString(count).length();
                assertEquals(digits, visibleDigits(small));
                assertEquals(digits, visibleDigits(large));
                assertTrue(numberHeight(small) <= numberHeight(normal));
                assertTrue(numberHeight(normal) <= numberHeight(large));
            }
        }
    }

    private static int paintedHeight(BufferedImage image) {
        int height = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            if ((image.getRGB(image.getWidth() / 2, y) >>> 24) == 255) {
                height++;
            }
        }
        return height;
    }

    private static int visibleDigits(BufferedImage image) {
        int digits = 0;
        boolean previousColumnHasInk = false;
        for (int x = 0; x < image.getWidth(); x++) {
            boolean hasInk = false;
            for (int y = 1; y < image.getHeight() - 1; y++) {
                int pixel = image.getRGB(x, y);
                if (isInk(pixel)) {
                    assertEquals("Number must be fully on the background", 255, pixel >>> 24);
                    hasInk = true;
                }
            }
            if (hasInk && !previousColumnHasInk) {
                digits++;
            }
            previousColumnHasInk = hasInk;
        }
        return digits;
    }

    private static int numberHeight(BufferedImage image) {
        int height = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (isInk(image.getRGB(x, y))) {
                    height++;
                    break;
                }
            }
        }
        return height;
    }

    private static boolean isInk(int pixel) {
        return (pixel >>> 24) != 0 && ((pixel >> 16) & 255) < 150;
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
