package gg.velox.launcher.ui;

import javafx.scene.Node;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Pane;

/**
 * Drag-to-reorder for the children of any {@link Pane} (the sidebar VBox, the
 * instance-card FlowPane, …). Attach it to a container and its children become
 * draggable handles that swap position on drop; a callback fires afterwards so
 * the caller can persist the new order.
 *
 * <p>Re-attachable: call {@link #enable} again after rebuilding a container's
 * children (cards get rebuilt constantly) to re-arm the new nodes.
 */
public final class DragReorder {

    // A private in-app format — we only carry the source index between handlers.
    private static final DataFormat INDEX = new DataFormat("application/x-volex-reorder");

    @FunctionalInterface
    public interface OnReorder { void reordered(int from, int to); }

    private DragReorder() {}

    public static void enable(Pane container, OnReorder onReorder) {
        var children = container.getChildren();
        for (Node node : children) {
            node.setOnDragDetected(e -> {
                Dragboard db = node.startDragAndDrop(TransferMode.MOVE);
                ClipboardContent cc = new ClipboardContent();
                cc.put(INDEX, container.getChildren().indexOf(node));
                db.setContent(cc);
                node.setOpacity(0.35);
                e.consume();
            });

            node.setOnDragOver(e -> {
                if (e.getGestureSource() != node && e.getDragboard().hasContent(INDEX))
                    e.acceptTransferModes(TransferMode.MOVE);
                e.consume();
            });

            // Subtle drop-target cue (inline style; these nodes style via classes,
            // so clearing back to "" on exit/drop is safe).
            node.setOnDragEntered(e -> {
                if (e.getGestureSource() != node && e.getDragboard().hasContent(INDEX))
                    node.setStyle("-fx-border-color: -volex-accent; -fx-border-width: 2px;");
                e.consume();
            });
            node.setOnDragExited(e -> { node.setStyle(""); e.consume(); });

            node.setOnDragDropped(e -> {
                Dragboard db = e.getDragboard();
                boolean ok = false;
                if (db.hasContent(INDEX)) {
                    int from = (int) db.getContent(INDEX);
                    int to = container.getChildren().indexOf(node);
                    if (from >= 0 && to >= 0 && from != to
                            && from < container.getChildren().size()) {
                        Node moved = container.getChildren().remove(from);
                        container.getChildren().add(to, moved);
                        ok = true;
                        if (onReorder != null) onReorder.reordered(from, to);
                    }
                }
                node.setStyle("");
                e.setDropCompleted(ok);
                e.consume();
            });

            node.setOnDragDone(e -> { node.setOpacity(1.0); e.consume(); });
        }
    }
}
