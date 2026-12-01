package io.github.alexp953.gitchanges;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.ColorChooserService;
import com.intellij.ui.ColorPickerListener;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.Color;
import java.util.List;

public final class BadgeConfigurable implements Configurable {
    private static final String COLOR_LABEL = "Color de fondo";
    // A listener makes the IDE picker offer Choose instead of copying to the clipboard.
    private static final ColorPickerListener CHOOSE_COLOR = new ColorPickerListener() {
        @Override
        public void colorChanged(Color color) {}

        @Override
        public void closed(Color color) {}
    };

    private JButton colorButton;
    private Color selectedColor;
    private ComboBox<BadgeSettings.Size> sizeBox;

    @Override
    public @NotNull String getDisplayName() {
        return "Cambios de Git";
    }

    @Override
    public @NotNull JComponent createComponent() {
        colorButton = new JButton();
        colorButton.addActionListener(event -> {
            var color = ColorChooserService.getInstance().showDialog(
                    colorButton, COLOR_LABEL, selectedColor, false, List.of(CHOOSE_COLOR));
            if (color != null) {
                selectColor(color);
            }
        });
        sizeBox = new ComboBox<>(BadgeSettings.Size.values(), JBUI.scale(110));
        reset();
        return FormBuilder.createFormBuilder()
                .addLabeledComponent(COLOR_LABEL, colorButton)
                .addLabeledComponent("Tamaño", sizeBox)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
    }

    @Override
    public boolean isModified() {
        return !BadgeSettings.getInstance().appearance().equals(selectedAppearance());
    }

    @Override
    public void apply() {
        BadgeSettings.getInstance().apply(selectedAppearance());
    }

    @Override
    public void reset() {
        var appearance = BadgeSettings.getInstance().appearance();
        selectColor(appearance.background());
        sizeBox.setSelectedItem(appearance.size());
    }

    private BadgeSettings.Appearance selectedAppearance() {
        return new BadgeSettings.Appearance(selectedColor, sizeBox.getItemAt(sizeBox.getSelectedIndex()));
    }

    private void selectColor(Color color) {
        selectedColor = new Color(color.getRGB());
        String hex = "#%06X".formatted(selectedColor.getRGB() & 0xFFFFFF);
        colorButton.setText(hex);
        colorButton.getAccessibleContext().setAccessibleName(COLOR_LABEL + " " + hex);
    }

    @Override
    public void disposeUIResources() {
        colorButton = null;
        sizeBox = null;
    }
}
