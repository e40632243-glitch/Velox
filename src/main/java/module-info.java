module gg.velox.launcher {
    requires javafx.controls;
    requires com.google.gson;
    requires jdk.httpserver;
    requires java.net.http;
    requires java.desktop;
    requires java.logging;
    requires java.prefs;
    requires jdk.management; // system RAM detection for the settings slider

    opens gg.velox.launcher.util to com.google.gson;
    opens gg.velox.launcher.game to com.google.gson;
    opens gg.velox.launcher.auth to com.google.gson;
    opens gg.velox.launcher.modrinth to com.google.gson;
    opens gg.velox.launcher.ui.views to com.google.gson; // skin library persistence
    exports gg.velox.launcher;
}