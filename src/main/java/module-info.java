module gg.velox.launcher {
    requires javafx.controls;
    requires javafx.fxml;
    requires org.controlsfx.controls;
    requires org.kordamp.ikonli.javafx;
    requires org.kordamp.ikonli.fontawesome5;
    requires com.google.gson;
    requires jdk.httpserver;
    requires java.net.http;
    requires java.desktop;
    requires java.logging;
    requires java.prefs;

    opens gg.velox.launcher.util to com.google.gson;
    opens gg.velox.launcher to javafx.fxml;
    opens gg.velox.launcher.game to com.google.gson;
    opens gg.velox.launcher.auth to com.google.gson;
    opens gg.velox.launcher.modrinth to com.google.gson;
    exports gg.velox.launcher;
}