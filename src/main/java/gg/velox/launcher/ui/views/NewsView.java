package gg.velox.launcher.ui.views;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public class NewsView extends VBox {

    private static final String NEWS_URL =
            "https://raw.githubusercontent.com/YOUR_GITHUB/volex-news/main/news.json";
    private static final HttpClient http = HttpClient.newHttpClient();
    private final VBox newsContainer = new VBox(12);

    public NewsView() {
        setSpacing(20);
        setPadding(new Insets(24));

        Label title = new Label("News");
        title.getStyleClass().add("hero-name");

        Label subtitle = new Label("Latest updates from the Volex team");
        subtitle.getStyleClass().add("hero-meta");

        newsContainer.setPadding(new Insets(4, 0, 0, 0));

        Label loading = new Label("Loading news...");
        loading.getStyleClass().add("hero-meta");
        newsContainer.getChildren().add(loading);

        getChildren().addAll(title, subtitle, newsContainer);

        loadNews();
    }

    private void loadNews() {
        new Thread(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(NEWS_URL))
                        .header("User-Agent", "VeloxLauncher/1.0")
                        .GET().build();
                HttpResponse<String> resp =
                        http.send(req, HttpResponse.BodyHandlers.ofString());
                JsonArray articles = JsonParser.parseString(resp.body()).getAsJsonArray();

                Platform.runLater(() -> {
                    newsContainer.getChildren().clear();
                    if (articles.isEmpty()) {
                        Label empty = new Label("No news yet.");
                        empty.getStyleClass().add("hero-meta");
                        newsContainer.getChildren().add(empty);
                        return;
                    }
                    for (int i = 0; i < articles.size(); i++) {
                        newsContainer.getChildren().add(
                                buildArticle(articles.get(i).getAsJsonObject()));
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    newsContainer.getChildren().clear();
                    newsContainer.getChildren().addAll(
                            buildFallbackNews()
                    );
                });
            }
        }, "news-fetch").start();
    }

    private VBox buildArticle(JsonObject obj) {
        String type    = obj.has("type") ? obj.get("type").getAsString() : "update";
        String heading = obj.has("title") ? obj.get("title").getAsString() : "";
        String body    = obj.has("body") ? obj.get("body").getAsString() : "";
        String date    = obj.has("date") ? obj.get("date").getAsString() : "";
        String tag     = obj.has("tag") ? obj.get("tag").getAsString() : type;

        return buildCard(heading, body, date, tag, typeColor(type));
    }

    private VBox buildCard(String heading, String body, String date,
                           String tag, String color) {
        VBox card = new VBox(10);
        card.getStyleClass().add("instance-card");
        card.setPadding(new Insets(18));
        card.setMaxWidth(720);

        // Tag + date row
        HBox meta = new HBox(10);
        meta.setAlignment(Pos.CENTER_LEFT);

        Label tagLabel = new Label(tag.toUpperCase());
        tagLabel.setStyle(
                "-fx-background-color: " + color + "22;" +
                        "-fx-text-fill: " + color + ";" +
                        "-fx-font-size: 10px;" +
                        "-fx-font-weight: bold;" +
                        "-fx-padding: 3 8 3 8;" +
                        "-fx-background-radius: 4px;"
        );

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label dateLabel = new Label(formatDate(date));
        dateLabel.setStyle("-fx-text-fill: #444; -fx-font-size: 11px;");

        meta.getChildren().addAll(tagLabel, spacer, dateLabel);

        Label titleLabel = new Label(heading);
        titleLabel.getStyleClass().add("inst-name");
        titleLabel.setWrapText(true);
        titleLabel.setStyle("-fx-font-size: 15px; -fx-text-fill: #eee;");

        Label bodyLabel = new Label(body);
        bodyLabel.getStyleClass().add("inst-ver");
        bodyLabel.setWrapText(true);
        bodyLabel.setLineSpacing(3);

        // Colored left accent bar
        HBox wrapper = new HBox(0);
        Region accent = new Region();
        accent.setMinWidth(3);
        accent.setMaxWidth(3);
        accent.setStyle("-fx-background-color: " + color + "; -fx-background-radius: 2px;");

        VBox content = new VBox(10, meta, titleLabel, bodyLabel);
        content.setPadding(new Insets(0, 0, 0, 12));
        HBox.setHgrow(content, Priority.ALWAYS);
        wrapper.getChildren().addAll(accent, content);

        card.getChildren().add(wrapper);
        return card;
    }

    // Fallback hardcoded news shown if GitHub fetch fails
    private java.util.List<VBox> buildFallbackNews() {
        return java.util.List.of(
                buildCard(
                        "Welcome to Volex!",
                        "Volex is a fast, modern Minecraft launcher with Modrinth integration, " +
                                "auto Java downloading, and performance-tuned JVM flags. " +
                                "More features are on the way — stay tuned.",
                        "2026-06-28", "ANNOUNCEMENT", "#dc2626"
                ),
                buildCard(
                        "Microsoft Login Note",
                        "Full Microsoft login requires Mojang API approval. " +
                                "Once approved, login will work seamlessly. " +
                                "In the meantime you can use dev mode to test all launcher features.",
                        "2026-06-28", "INFO", "#0EA5E9"
                ),
                buildCard(
                        "Coming Soon",
                        "Discord Rich Presence, cloud config sync, auto-updates, " +
                                "and a modular HUD editor are all in the pipeline.",
                        "2026-06-28", "ROADMAP", "#16A34A"
                )
        );
    }

    private String typeColor(String type) {
        return switch (type.toLowerCase()) {
            case "update"       -> "#dc2626";
            case "announcement" -> "#dc2626";
            case "info"         -> "#0EA5E9";
            case "roadmap"      -> "#16A34A";
            case "warning"      -> "#D97706";
            default             -> "#666666";
        };
    }

    private String formatDate(String iso) {
        try {
            Instant instant = Instant.parse(iso.length() == 10
                    ? iso + "T00:00:00Z" : iso);
            return DateTimeFormatter.ofPattern("MMM d, yyyy")
                    .withZone(ZoneId.systemDefault())
                    .format(instant);
        } catch (Exception e) {
            return iso;
        }
    }
}