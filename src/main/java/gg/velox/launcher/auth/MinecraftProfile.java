package gg.velox.launcher.auth;

public class MinecraftProfile {
    public String username;
    public String uuid;
    public String minecraftAccessToken;
    public String skinUrl;
    public String refreshToken; // saved to disk for silent re-login

    public MinecraftProfile(String username, String uuid, String minecraftAccessToken,
                            String skinUrl, String refreshToken) {
        this.username = username;
        this.uuid = uuid;
        this.minecraftAccessToken = minecraftAccessToken;
        this.skinUrl = skinUrl;
        this.refreshToken = refreshToken;
    }
}