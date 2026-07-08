package gg.velox.launcher.ui;

import javafx.animation.Animation;
import javafx.animation.RotateTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.*;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.CullFace;
import javafx.scene.shape.MeshView;
import javafx.scene.shape.TriangleMesh;
import javafx.scene.shape.VertexFormat;
import javafx.scene.transform.Rotate;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.Objects;

/**
 * A real, rotating 3D Minecraft player model built from the skin texture.
 *
 * <p>Each body part is a custom {@link TriangleMesh} box whose six faces are
 * UV-mapped to the standard Minecraft skin atlas (the canonical box unwrap:
 * top/bottom on the top row, the four sides in a strip below). Base + overlay
 * ("second layer") parts are rendered; overlays are inflated slightly so the
 * base shows through their transparent texels. The model auto-spins and can be
 * dragged to rotate.
 */
public final class SkinModel3D {

    private SkinModel3D() {}

    /**
     * A self-contained, interactive 3D skin viewer node — auto-spinning, and
     * drag-to-rotate. Embed it anywhere (the profile shows it inline as the
     * default skin view); {@link #show} just wraps it in a dialog.
     */
    public static Region viewer(Image skin, boolean slim, double width, double height) {
        Group model = buildModel(skin, slim);

        Rotate rotX = new Rotate(-8, Rotate.X_AXIS);
        Rotate rotY = new Rotate(0, Rotate.Y_AXIS);
        model.getTransforms().addAll(rotX, rotY);

        Group world = new Group(model);
        SubScene sub = new SubScene(world, width, height, true, SceneAntialiasing.BALANCED);
        PerspectiveCamera cam = new PerspectiveCamera(true);
        cam.setNearClip(0.1);
        cam.setFarClip(2000);
        cam.setTranslateZ(-90);
        cam.setFieldOfView(35);
        sub.setCamera(cam);

        RotateTransition spin = new RotateTransition(Duration.seconds(9), model);
        spin.setAxis(Rotate.Y_AXIS);
        spin.setByAngle(360);
        spin.setCycleCount(Animation.INDEFINITE);
        spin.setInterpolator(javafx.animation.Interpolator.LINEAR);
        spin.play();

        final double[] anchor = new double[4];
        StackPane holder = new StackPane(sub);
        holder.setMinSize(width, height);
        holder.setPrefSize(width, height);
        sub.widthProperty().bind(holder.widthProperty());
        sub.heightProperty().bind(holder.heightProperty());

        holder.setOnMousePressed(e -> {
            spin.pause();
            anchor[0] = e.getSceneX(); anchor[1] = e.getSceneY();
            anchor[2] = rotY.getAngle(); anchor[3] = rotX.getAngle();
        });
        holder.setOnMouseDragged(e -> {
            rotY.setAngle(anchor[2] + (e.getSceneX() - anchor[0]) * 0.5);
            rotX.setAngle(clamp(anchor[3] - (e.getSceneY() - anchor[1]) * 0.5, -80, 80));
        });
        // Resume spinning shortly after the user lets go.
        holder.setOnMouseReleased(e -> {
            javafx.animation.PauseTransition p = new javafx.animation.PauseTransition(Duration.seconds(2));
            p.setOnFinished(ev -> spin.play());
            p.play();
        });
        holder.setStyle("-fx-cursor: hand;");
        return holder;
    }

    public static void show(Stage owner, Image skin, boolean slim, String username) {
        Region viewer = viewer(skin, slim, 360, 460);

        Label title = new Label(username == null ? "Skin Preview" : username + "'s Skin");
        title.getStyleClass().add("form-title");
        Label hint = new Label("drag to rotate · auto-spinning");
        hint.getStyleClass().add("form-label");

        Button close = new Button("Close");
        close.getStyleClass().add("launch-btn");

        VBox root = new VBox(10, title, hint, viewer, close);
        root.getStyleClass().add("dialog-root");
        root.setAlignment(Pos.TOP_CENTER);
        root.setPadding(new Insets(18));

        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.NONE);
        dialog.setTitle("3D Skin");
        close.setOnAction(e -> dialog.close());

        Scene scene = new Scene(root);
        scene.getStylesheets().add(Objects.requireNonNull(
                SkinModel3D.class.getResource("/css/velox.css")).toExternalForm());
        dialog.setScene(scene);
        dialog.show();
    }

    // ── Model assembly ──────────────────────────────────────────────────────────

    private static Group buildModel(Image skin, boolean slim) {
        Group g = new Group();
        int aw = slim ? 3 : 4;            // arm width
        double armX = 4 + aw / 2.0;       // body half (4) + arm half

        // Base layer — anchors are the skin-atlas top-left of each part's unwrap.
        addBox(g, skin, 0,   -14, 0, 8, 8, 8,  0, 0);   // head  (y 0..8  → center -14 with body below)
        addBox(g, skin, 0,    0,  0, 8, 12, 4, 16, 16); // body  (y 8..20 → center 0)
        addBox(g, skin, -armX, 0, 0, aw, 12, 4, 40, 16);// right arm
        addBox(g, skin,  armX, 0, 0, aw, 12, 4, slim ? 32 : 40, slim ? 48 : 16); // left arm
        addBox(g, skin, -2,   13, 0, 4, 12, 4, 0, 16);  // right leg (y 20..32)
        addBox(g, skin,  2,   13, 0, 4, 12, 4, 16, 48); // left leg

        // Overlay layer (second layer) — inflated so base shows through gaps.
        double io = 0.5;
        addBoxInflated(g, skin, 0,   -14, 0, 8, 8, 8, 32, 0, io);   // hat
        addBoxInflated(g, skin, 0,    0,  0, 8, 12, 4, 16, 32, io); // jacket
        addBoxInflated(g, skin, -armX, 0, 0, aw, 12, 4, 40, 32, io);// right sleeve
        addBoxInflated(g, skin,  armX, 0, 0, aw, 12, 4, 48, 48, io);// left sleeve
        addBoxInflated(g, skin, -2,   13, 0, 4, 12, 4, 0, 32, io);  // right pant
        addBoxInflated(g, skin,  2,   13, 0, 4, 12, 4, 0, 48, io);  // left pant

        // Model is authored with +Y down; head sits above. Centered near origin.
        return g;
    }

    private static void addBox(Group g, Image skin, double cx, double cy, double cz,
                               int w, int h, int d, int u, int v) {
        g.getChildren().add(boxView(skin, cx, cy, cz, w, h, d, u, v, 0));
    }

    private static void addBoxInflated(Group g, Image skin, double cx, double cy, double cz,
                                       int w, int h, int d, int u, int v, double inflate) {
        g.getChildren().add(boxView(skin, cx, cy, cz, w, h, d, u, v, inflate));
    }

    /** Build one UV-mapped box as a MeshView. */
    private static MeshView boxView(Image skin, double cx, double cy, double cz,
                                    int w, int h, int d, int u, int v, double inflate) {
        double hw = w / 2.0 + inflate, hh = h / 2.0 + inflate, hd = d / 2.0 + inflate;
        double iw = skin.getWidth(), ih = skin.getHeight();

        TriangleMesh mesh = new TriangleMesh(VertexFormat.POINT_TEXCOORD);
        // 8 corners.
        mesh.getPoints().addAll(
                f(cx - hw), f(cy - hh), f(cz - hd),  // 0
                f(cx + hw), f(cy - hh), f(cz - hd),  // 1
                f(cx - hw), f(cy + hh), f(cz - hd),  // 2
                f(cx + hw), f(cy + hh), f(cz - hd),  // 3
                f(cx - hw), f(cy - hh), f(cz + hd),  // 4
                f(cx + hw), f(cy - hh), f(cz + hd),  // 5
                f(cx - hw), f(cy + hh), f(cz + hd),  // 6
                f(cx + hw), f(cy + hh), f(cz + hd)); // 7

        // Standard box unwrap (pixels): each face is (px, py, pw, ph).
        // front = +Z, back = -Z, left = +X, right = -X, top = -Y (up), bottom = +Y.
        // Corner order per face: topLeft, topRight, bottomLeft, bottomRight.
        addFace(mesh, iw, ih, 4, 5, 6, 7, u + d,       v + d, w, h); // front (+Z)
        addFace(mesh, iw, ih, 1, 0, 3, 2, u + 2*d + w, v + d, w, h); // back  (-Z)
        addFace(mesh, iw, ih, 5, 1, 7, 3, u + d + w,   v + d, d, h); // left  (+X)
        addFace(mesh, iw, ih, 0, 4, 2, 6, u,           v + d, d, h); // right (-X)
        addFace(mesh, iw, ih, 0, 1, 4, 5, u + d,       v,     w, d); // top   (-Y)
        addFace(mesh, iw, ih, 6, 7, 2, 3, u + d + w,   v,     w, d); // bottom(+Y)

        MeshView mv = new MeshView(mesh);
        mv.setCullFace(CullFace.NONE); // both sides visible — winding-agnostic
        PhongMaterial mat = new PhongMaterial();
        mat.setDiffuseMap(skin);
        mat.setSpecularColor(Color.TRANSPARENT);
        mv.setMaterial(mat);
        return mv;
    }

    /**
     * Append one quad face: 4 texcoords from the pixel rect and 2 triangles
     * wired to the given corner points in (TL, TR, BL, BR) order.
     */
    private static void addFace(TriangleMesh mesh, double iw, double ih,
                                int pTL, int pTR, int pBL, int pBR,
                                int px, int py, int pw, int ph) {
        int t = mesh.getTexCoords().size() / 2;
        float u0 = (float) (px / iw),        v0 = (float) (py / ih);
        float u1 = (float) ((px + pw) / iw), v1 = (float) ((py + ph) / ih);
        mesh.getTexCoords().addAll(
                u0, v0,   // TL → t
                u1, v0,   // TR → t+1
                u0, v1,   // BL → t+2
                u1, v1);  // BR → t+3
        // Two triangles: (TL, BL, TR) and (TR, BL, BR).
        mesh.getFaces().addAll(
                pTL, t, pBL, t + 2, pTR, t + 1,
                pTR, t + 1, pBL, t + 2, pBR, t + 3);
    }

    private static float f(double v) { return (float) v; }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
