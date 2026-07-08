package gg.velox.launcher.ui;

import gg.velox.launcher.game.Instance;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.nio.file.Files;

/**
 * Icon tile for an instance: the Modrinth pack icon when one was downloaded at
 * install time, otherwise a colored letter tile whose hue is derived from the
 * instance name (stable across restarts).
 */
public final class InstanceIcons {

    private InstanceIcons() {}

    public static Node tile(Instance instance, int size) {
        if (Files.exists(instance.iconFile())) {
            try {
                ImageView iv = new ImageView(new Image(
                        instance.iconFile().toUri().toString(), size, size, true, true, true));
                iv.setFitWidth(size);
                iv.setFitHeight(size);
                Rectangle clip = new Rectangle(size, size);
                clip.setArcWidth(size / 3.0);
                clip.setArcHeight(size / 3.0);
                iv.setClip(clip);
                return iv;
            } catch (Exception ignored) {}
        }
        String letter = instance.name == null || instance.name.isEmpty()
                ? "?" : instance.name.substring(0, 1).toUpperCase();
        Color color = Color.hsb(Math.abs(instance.name == null ? 0 : instance.name.hashCode()) % 360, 0.55, 0.85);
        Rectangle bg = new Rectangle(size, size);
        bg.setArcWidth(size / 3.0);
        bg.setArcHeight(size / 3.0);
        bg.setFill(color.deriveColor(0, 1, 1, 0.18));
        Label l = new Label(letter);
        l.setStyle("-fx-text-fill: " + toHex(color) + "; -fx-font-weight: bold; -fx-font-size: "
                + (size / 2) + "px;");
        StackPane tile = new StackPane(bg, l);
        tile.setMinSize(size, size);
        tile.setMaxSize(size, size);
        return tile;
    }

    private static String toHex(Color c) {
        return String.format("#%02x%02x%02x",
                (int) (c.getRed() * 255), (int) (c.getGreen() * 255), (int) (c.getBlue() * 255));
    }
}
