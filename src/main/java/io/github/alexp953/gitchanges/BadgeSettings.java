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
    static final Color DEFAULT_BACKGROUND = new Color(0xB3261E);

    @Topic.AppLevel
    static final Topic<Listener> CHANGED = Topic.create("Git changes badge settings", Listener.class,
            Topic.BroadcastDirection.NONE);

    public interface Listener {
        void badgeSettingsChanged();
    }

    public static final class Preferences {
        public int backgroundRgb = DEFAULT_BACKGROUND.getRGB() & 0xFFFFFF;
    }

    private volatile Color background = DEFAULT_BACKGROUND;

    static BadgeSettings getInstance() {
        return ApplicationManager.getApplication().getService(BadgeSettings.class);
    }

    Color background() {
        return background;
    }

    void apply(Color color) {
        var application = ApplicationManager.getApplication();
        application.assertIsDispatchThread();
        var opaque = new Color(color.getRGB());
        if (!background.equals(opaque)) {
            background = opaque;
            application.getMessageBus().syncPublisher(CHANGED).badgeSettingsChanged();
        }
    }

    @Override
    public @NotNull Preferences getState() {
        var preferences = new Preferences();
        preferences.backgroundRgb = background.getRGB() & 0xFFFFFF;
        return preferences;
    }

    @Override
    public void loadState(@NotNull Preferences preferences) {
        background = new Color(preferences.backgroundRgb);
    }
}
