package io.github.alexp953.gitchanges;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.RoamingType;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.messages.Topic;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;

@Service(Service.Level.APP)
@State(name = "GitChangesBadgeSettings", reloadable = false, storages = @Storage(value = "gitChangesBadge.xml",
        roamingType = RoamingType.DISABLED))
public final class BadgeSettings implements PersistentStateComponent<BadgeSettings.Preferences> {
    private static final Color DEFAULT_BACKGROUND = new Color(0xB3261E);

    @Topic.AppLevel
    static final Topic<Listener> CHANGED = Topic.create("Git changes badge settings", Listener.class,
            Topic.BroadcastDirection.NONE);

    public interface Listener {
        void badgeSettingsChanged();
    }

    enum Size {
        SMALL("Pequeño", 18),
        NORMAL("Normal", 20),
        LARGE("Grande", 24);

        private final String label;
        final int units;

        Size(String label, int units) {
            this.label = label;
            this.units = units;
        }

        static Size fromId(String id) {
            for (var size : values()) {
                if (size.name().equals(id)) {
                    return size;
                }
            }
            return NORMAL;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    record Appearance(Color background, Size size) {}

    public static final class Preferences {
        public int backgroundRgb = DEFAULT_BACKGROUND.getRGB() & 0xFFFFFF;
        public String size = Size.NORMAL.name();
    }

    private volatile Appearance appearance = new Appearance(DEFAULT_BACKGROUND, Size.NORMAL);

    static BadgeSettings getInstance() {
        return ApplicationManager.getApplication().getService(BadgeSettings.class);
    }

    Appearance appearance() {
        return appearance;
    }

    void apply(Appearance selected) {
        var application = ApplicationManager.getApplication();
        application.assertIsDispatchThread();
        if (!appearance.equals(selected)) {
            appearance = selected;
            application.getMessageBus().syncPublisher(CHANGED).badgeSettingsChanged();
        }
    }

    @Override
    public @NotNull Preferences getState() {
        var current = appearance;
        var preferences = new Preferences();
        preferences.backgroundRgb = current.background().getRGB() & 0xFFFFFF;
        preferences.size = current.size().name();
        return preferences;
    }

    @Override
    public void loadState(@NotNull Preferences preferences) {
        appearance = new Appearance(new Color(preferences.backgroundRgb), Size.fromId(preferences.size));
    }
}
