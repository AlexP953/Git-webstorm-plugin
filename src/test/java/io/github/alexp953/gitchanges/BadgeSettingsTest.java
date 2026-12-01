package io.github.alexp953.gitchanges;

import com.intellij.util.xmlb.XmlSerializer;
import org.jdom.Element;
import org.junit.Test;

import java.awt.Color;

import static org.junit.Assert.assertEquals;

public class BadgeSettingsTest {
    @Test
    public void restoresBothPreferencesFromXml() {
        var settings = new BadgeSettings();
        var preferences = new BadgeSettings.Preferences();
        preferences.backgroundRgb = 0x1B365D;
        preferences.size = "LARGE";
        settings.loadState(preferences);

        var restored = new BadgeSettings();
        restored.loadState(XmlSerializer.deserialize(XmlSerializer.serialize(settings.getState()),
                BadgeSettings.Preferences.class));
        assertEquals(new BadgeSettings.Appearance(new Color(0x1B365D), BadgeSettings.Size.LARGE),
                restored.appearance());
    }

    @Test
    public void keepsAnExistingColorWithoutASavedSize() {
        var options = new Element("state")
                .addContent(new Element("option").setAttribute("name", "backgroundRgb")
                        .setAttribute("value", Integer.toString(0xE8DCA8)));
        var restored = new BadgeSettings();
        restored.loadState(XmlSerializer.deserialize(options, BadgeSettings.Preferences.class));
        assertEquals(new BadgeSettings.Appearance(new Color(0xE8DCA8), BadgeSettings.Size.NORMAL),
                restored.appearance());
    }
}
