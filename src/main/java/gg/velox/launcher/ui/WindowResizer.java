package gg.velox.launcher.ui;

import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * Edge-drag resizing for an {@link javafx.stage.StageStyle#UNDECORATED} stage.
 * Without this the window is permanently stuck at its initial size — the OS
 * only provides resize handles for decorated windows.
 *
 * <p>An 6px band along each edge/corner changes the cursor and lets the user
 * drag to resize, respecting the stage's min width/height. Events inside the
 * band are consumed so they don't fall through to the title-bar drag handler.
 */
public final class WindowResizer {

    private static final double BORDER = 6;

    private WindowResizer() {}

    public static void install(Stage stage, Scene scene) {
        Cursor[] active = {Cursor.DEFAULT};
        // Geometry captured on press so the anchored edges stay put while dragging.
        double[] start = new double[6]; // x, y, w, h, screenX, screenY

        scene.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_MOVED, e -> {
            if (isMaximized(stage)) { scene.setCursor(Cursor.DEFAULT); return; }
            Cursor c = cursorFor(e.getX(), e.getY(), scene.getWidth(), scene.getHeight());
            active[0] = c;
            scene.setCursor(c);
        });

        scene.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, e -> {
            if (active[0] == Cursor.DEFAULT || isMaximized(stage)) return;
            start[0] = stage.getX();
            start[1] = stage.getY();
            start[2] = stage.getWidth();
            start[3] = stage.getHeight();
            start[4] = e.getScreenX();
            start[5] = e.getScreenY();
            e.consume();
        });

        scene.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_DRAGGED, e -> {
            Cursor c = active[0];
            if (c == Cursor.DEFAULT || isMaximized(stage)) return;

            double dx = e.getScreenX() - start[4];
            double dy = e.getScreenY() - start[5];

            if (c == Cursor.E_RESIZE || c == Cursor.NE_RESIZE || c == Cursor.SE_RESIZE)
                stage.setWidth(clampW(stage, start[2] + dx));

            if (c == Cursor.S_RESIZE || c == Cursor.SW_RESIZE || c == Cursor.SE_RESIZE)
                stage.setHeight(clampH(stage, start[3] + dy));

            if (c == Cursor.W_RESIZE || c == Cursor.NW_RESIZE || c == Cursor.SW_RESIZE) {
                double w = clampW(stage, start[2] - dx);
                stage.setX(start[0] + (start[2] - w));
                stage.setWidth(w);
            }

            if (c == Cursor.N_RESIZE || c == Cursor.NW_RESIZE || c == Cursor.NE_RESIZE) {
                double h = clampH(stage, start[3] - dy);
                stage.setY(start[1] + (start[3] - h));
                stage.setHeight(h);
            }
            e.consume();
        });
    }

    /** True for the OS flag OR MainWindow's taskbar-aware pseudo-maximize. */
    private static boolean isMaximized(Stage stage) {
        return stage.isMaximized()
                || Boolean.TRUE.equals(stage.getProperties().get(MainWindow.MAXIMIZED_PROP));
    }

    private static Cursor cursorFor(double x, double y, double w, double h) {
        boolean n = y < BORDER, s = y > h - BORDER, e = x > w - BORDER, west = x < BORDER;
        if (n && west) return Cursor.NW_RESIZE;
        if (n && e)    return Cursor.NE_RESIZE;
        if (s && west) return Cursor.SW_RESIZE;
        if (s && e)    return Cursor.SE_RESIZE;
        if (n)         return Cursor.N_RESIZE;
        if (s)         return Cursor.S_RESIZE;
        if (e)         return Cursor.E_RESIZE;
        if (west)      return Cursor.W_RESIZE;
        return Cursor.DEFAULT;
    }

    private static double clampW(Stage s, double w) {
        return Math.max(s.getMinWidth(), w);
    }

    private static double clampH(Stage s, double h) {
        return Math.max(s.getMinHeight(), h);
    }
}
