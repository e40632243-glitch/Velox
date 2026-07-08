package gg.velox.launcher.ui.views;

import gg.velox.launcher.game.Instance;
import gg.velox.launcher.game.InstanceManager;
import gg.velox.launcher.modrinth.ModrinthAPI;
import gg.velox.launcher.modrinth.ModrinthInstaller;
import gg.velox.launcher.ui.Animations;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;

public class ModrinthView extends VBox {

    private static final int PAGE_SIZE = 20;

    private final ModrinthAPI api = new ModrinthAPI();
    private final InstanceManager instanceManager = InstanceManager.shared();
    private final FlowPane resultsPane = new FlowPane();
    private final TextField searchField = new TextField();
    private final Label statusLabel = new Label("Loading popular modpacks...");
    private final ComboBox<String> loaderFilter = new ComboBox<>();
    private final ComboBox<String> versionFilter = new ComboBox<>();
    private final Button loadMoreBtn = new Button("Load more");
    private int offset = 0;
    private ConsoleView consoleView;
    private Runnable onInstanceInstalled;

    public ModrinthView() {
        setSpacing(16);
        setPadding(new Insets(24));

        Label title = new Label("Modrinth");
        title.getStyleClass().add("hero-name");

        searchField.setPromptText("Search modpacks...");
        searchField.setPrefWidth(320);
        searchField.setOnAction(e -> doSearch());

        Button searchBtn = new Button("Search");
        searchBtn.getStyleClass().add("launch-btn");
        Animations.addButtonPress(searchBtn);
        searchBtn.setOnAction(e -> doSearch());

        loaderFilter.getItems().addAll("Any", "Fabric", "Quilt", "Forge", "NeoForge");
        loaderFilter.setValue("Any");
        loaderFilter.setOnAction(e -> doSearch());

        versionFilter.getItems().add("Any");
        versionFilter.setValue("Any");
        versionFilter.setOnAction(e -> doSearch());
        loadVersionFilter();

        HBox searchBar = new HBox(10, searchField, searchBtn, loaderFilter, versionFilter);
        searchBar.setAlignment(Pos.CENTER_LEFT);

        statusLabel.getStyleClass().add("hero-meta");

        resultsPane.setHgap(12);
        resultsPane.setVgap(12);

        loadMoreBtn.getStyleClass().add("filter-btn");
        loadMoreBtn.setVisible(false);
        loadMoreBtn.setManaged(false);
        Animations.addButtonPress(loadMoreBtn);
        loadMoreBtn.setOnAction(e -> loadPage(false));

        getChildren().addAll(title, searchBar, statusLabel, resultsPane, loadMoreBtn);
        Animations.staggerSlideUp(List.of(title, searchBar, statusLabel));
        doSearch();
    }

    private void loadVersionFilter() {
        Thread versionFilterThread = new Thread(() -> {
            try {
                List<gg.velox.launcher.game.VersionManifest.VersionEntry> releases =
                        new gg.velox.launcher.game.VersionManifest().fetchReleaseVersions();
                Platform.runLater(() -> {
                    for (int i = 0; i < Math.min(30, releases.size()); i++)
                        versionFilter.getItems().add(releases.get(i).id);
                });
            } catch (Exception ignored) {
                // Filter stays "Any" if the manifest is unreachable.
            }
        }, "version-filter");
        versionFilterThread.setDaemon(true);
        versionFilterThread.start();
    }

    public void setConsoleView(ConsoleView consoleView) {
        this.consoleView = consoleView;
    }

    public void setOnInstanceInstalled(Runnable callback) {
        this.onInstanceInstalled = callback;
    }

    /** Bumped on every fresh search so an in-flight page can't append stale results. */
    private int searchGeneration = 0;

    private void doSearch() {
        searchGeneration++;
        offset = 0;
        resultsPane.getChildren().clear();
        loadPage(true);
    }

    private void loadPage(boolean fresh) {
        String query = searchField.getText();
        String loader = loaderFilter.getValue();
        String version = versionFilter.getValue();
        int generation = searchGeneration;
        statusLabel.setText(fresh ? "Searching..." : "Loading more...");
        loadMoreBtn.setDisable(true);

        Thread searchThread = new Thread(() -> {
            try {
                List<ModrinthAPI.ModrinthProject> results =
                        api.search(query, loader, version, PAGE_SIZE, offset);
                Platform.runLater(() -> {
                    if (generation != searchGeneration) return; // superseded by a newer search
                    offset += results.size();
                    statusLabel.setText(offset + " modpacks shown");
                    List<javafx.scene.Node> added = new ArrayList<>();
                    for (ModrinthAPI.ModrinthProject p : results) {
                        VBox card = buildCard(p);
                        resultsPane.getChildren().add(card);
                        added.add(card);
                    }
                    Animations.staggerSlideUp(added);
                    boolean more = results.size() == PAGE_SIZE;
                    loadMoreBtn.setVisible(more);
                    loadMoreBtn.setManaged(more);
                    loadMoreBtn.setDisable(false);
                    if (fresh && results.isEmpty())
                        statusLabel.setText("No modpacks match those filters.");
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    if (generation != searchGeneration) return;
                    statusLabel.setText("Search failed: " + e.getMessage());
                    loadMoreBtn.setDisable(false);
                });
            }
        }, "modrinth-search");
        searchThread.setDaemon(true);
        searchThread.start();
    }

    private VBox buildCard(ModrinthAPI.ModrinthProject project) {
        VBox card = new VBox(8);
        card.getStyleClass().add("instance-card");
        card.setPadding(new Insets(12));
        card.setPrefWidth(260);

        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);

        if (project.iconUrl != null) {
            try {
                ImageView icon = new ImageView(new Image(project.iconUrl, 40, 40, true, true, true));
                icon.setFitWidth(40);
                icon.setFitHeight(40);
                icon.setStyle("-fx-background-radius: 6px;");
                header.getChildren().add(icon);
            } catch (Exception ignored) {}
        }

        VBox titleBox = new VBox(2);
        Label name = new Label(project.title);
        name.getStyleClass().add("inst-name");
        name.setWrapText(true);
        Label downloads = new Label(formatNumber(project.downloads) + " downloads");
        downloads.getStyleClass().add("inst-ver");
        titleBox.getChildren().addAll(name, downloads);
        HBox.setHgrow(titleBox, Priority.ALWAYS);
        header.getChildren().add(titleBox);

        Label desc = new Label(project.description);
        desc.getStyleClass().add("inst-ver");
        desc.setWrapText(true);
        desc.setMaxHeight(48);

        HBox tags = new HBox(4);
        for (String loader : project.loaders) {
            Label tag = new Label(loader);
            tag.getStyleClass().add("inst-ver");
            tag.setStyle("-fx-background-color: #1a1a1a; -fx-padding: 2 8 2 8; " +
                    "-fx-background-radius: 4; -fx-text-fill: #555;");
            tags.getChildren().add(tag);
        }

        Button installBtn = new Button("Install");
        installBtn.getStyleClass().add("launch-btn");
        installBtn.setMaxWidth(Double.MAX_VALUE);
        Animations.addButtonPress(installBtn);
        installBtn.setOnAction(e -> showVersionPicker(project, installBtn));

        card.getChildren().addAll(header, desc, tags, installBtn);
        Animations.addCardHover(card);
        return card;
    }

    private void showVersionPicker(ModrinthAPI.ModrinthProject project, Button installBtn) {
        installBtn.setDisable(true);
        installBtn.setText("Loading...");

        Thread versionsThread = new Thread(() -> {
            try {
                List<ModrinthAPI.ModrinthVersion> versions = api.getVersions(project.projectId);
                Platform.runLater(() -> {
                    installBtn.setDisable(false);
                    installBtn.setText("Install");

                    if (versions.isEmpty()) {
                        installBtn.setText("No versions");
                        return;
                    }

                    ContextMenu menu = new ContextMenu();
                    for (ModrinthAPI.ModrinthVersion v : versions.subList(0, Math.min(10, versions.size()))) {
                        String label = v.versionNumber
                                + " — " + (v.gameVersions.isEmpty() ? "?" : v.gameVersions.get(0))
                                + " " + (v.loaders.isEmpty() ? "" : v.loaders.get(0));
                        MenuItem item = new MenuItem(label);
                        item.setOnAction(ev -> installVersion(project, v, installBtn));
                        menu.getItems().add(item);
                    }
                    menu.show(installBtn, javafx.geometry.Side.BOTTOM, 0, 0);
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    installBtn.setDisable(false);
                    installBtn.setText("Install");
                    statusLabel.setText("Failed to load versions: " + e.getMessage());
                });
            }
        }, "modrinth-versions");
        versionsThread.setDaemon(true);
        versionsThread.start();
    }

    private void installVersion(ModrinthAPI.ModrinthProject project,
                                ModrinthAPI.ModrinthVersion version,
                                Button installBtn) {
        installBtn.setDisable(true);
        installBtn.setText("Installing...");
        statusLabel.setText("Installing " + project.title + "...");

        Thread installThread = new Thread(() -> {
            try {
                Instance installed = ModrinthInstaller.install(
                        project, version, instanceManager, progress -> {
                            Platform.runLater(() -> statusLabel.setText(progress));
                            if (consoleView != null) consoleView.appendLog("[Modrinth] " + progress);
                        });

                Platform.runLater(() -> {
                    installBtn.setDisable(false);
                    installBtn.setText("Installed ✓");
                    statusLabel.setText("\"" + installed.name + "\" added to Instances — go play!");
                    gg.velox.launcher.ui.Toast.show("\"" + installed.name + "\" installed");
                    if (onInstanceInstalled != null) onInstanceInstalled.run();
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    installBtn.setDisable(false);
                    installBtn.setText("Install");
                    statusLabel.setText("Install failed: " + e.getMessage());
                    gg.velox.launcher.ui.Toast.error("Install failed — see status");
                    Animations.shake(installBtn);
                });
                if (consoleView != null) consoleView.appendLog("[ERROR] " + e.getMessage());
            }
        }, "modrinth-install");
        installThread.setDaemon(true);
        installThread.start();
    }

    private String formatNumber(int n) {
        return NumberFormat.getInstance().format(n);
    }
}