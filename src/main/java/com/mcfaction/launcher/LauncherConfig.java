package com.mcfaction.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.UUID;

/** Local launcher settings (install dir, RAM, volume, and the signed-in session) - stored in
 *  %APPDATA%/.furymc/launcher.properties. The player signs in with their account on the website (see
 *  {@link SiteAuth}); what is kept here between two launches is that session's access token, never the
 *  password, and only when "Rester connecté" was left ticked. */
public class LauncherConfig {

    private static final String APP_FOLDER_NAME = ".furymc";
    private static final String PROPERTIES_FILE = "launcher.properties";

    private static final String DEFAULT_SITE_URL = "https://furymc.fr";

    private static final int DEFAULT_RAM_MB = 2048;
    public static final int MIN_RAM_MB = 1024;
    public static final int MAX_RAM_MB = 8192;

    private final Path configDir;
    private final Path installDir;
    private final Properties properties = new Properties();

    public LauncherConfig() {
        String appData = System.getenv("APPDATA");
        Path base = appData != null ? Path.of(appData) : Path.of(System.getProperty("user.home"));
        configDir = base.resolve(APP_FOLDER_NAME);
        // Flat layout, matching comparable third-party clients (Velthar, Vanadia): everything - JRE,
        // libraries, the actual game dir - lives directly under .furymc, no "instance" wrapper folder.
        installDir = configDir;
        ensureVisibleConfigDir();
        load();
    }

    /**
     * The leading dot is just a naming convention on Windows (unlike Unix, it does not hide anything
     * by itself). Deliberately kept un-hidden (dos:hidden = false, not just "not set") so a player can
     * reach it from Explorer - e.g. to drop files into resourcepacks/ - without
     * enabling "show hidden files". Explicitly clearing the attribute (rather than just never setting
     * it) also un-hides folders left over from before this was the behavior. Best-effort only: never
     * worth failing launcher startup over.
     */
    private void ensureVisibleConfigDir() {
        try {
            Files.createDirectories(configDir);
            Files.setAttribute(configDir, "dos:hidden", false);
        } catch (Exception e) {
            // Not fatal - worst case the folder keeps whatever visibility it already had.
        }
    }

    private void load() {
        Path file = configDir.resolve(PROPERTIES_FILE);
        if (!Files.exists(file)) {
            return;
        }
        try (InputStream in = Files.newInputStream(file)) {
            properties.load(in);
        } catch (IOException e) {
            // Corrupt/missing config just means defaults apply - not worth failing the launcher over.
        }
    }

    public void save() {
        try {
            Files.createDirectories(configDir);
            try (OutputStream out = Files.newOutputStream(configDir.resolve(PROPERTIES_FILE))) {
                properties.store(out, "FuryMc Launcher settings");
            }
        } catch (IOException e) {
            throw new LauncherException("Could not save launcher settings", e);
        }
    }

    public String getUsername() {
        return properties.getProperty("username", "");
    }

    public void setUsername(String username) {
        properties.setProperty("username", username);
    }

    /** Where the website is - the address {@link SiteAuth} signs in against. Can be pointed elsewhere
     *  with a {@code siteUrl=} line in launcher.properties (a test site, a new domain). */
    public String getSiteUrl() {
        String url = properties.getProperty("siteUrl", "")
            .trim();
        return url.isEmpty() ? DEFAULT_SITE_URL : url;
    }

    /** The kept session's access token, or "" when nobody stays signed in. */
    public String getSessionToken() {
        return properties.getProperty("sessionToken", "");
    }

    /** The uuid that goes with the kept session (32 hex digits), or "". */
    public String getSessionUuid() {
        return properties.getProperty("sessionUuid", "");
    }

    /** Whether "Rester connecté" was ticked the last time - it comes back the way the player left it. */
    public boolean getKeepSession() {
        return !"false".equals(properties.getProperty("keepSession"));
    }

    public void setKeepSession(boolean keep) {
        properties.setProperty("keepSession", String.valueOf(keep));
    }

    /** Remembers the signed-in account for the next launch. */
    public void setSession(String username, String uuid, String token) {
        properties.setProperty("username", username);
        properties.setProperty("sessionUuid", uuid);
        properties.setProperty("sessionToken", token);
    }

    /** Forgets the session (the pseudo stays, to pre-fill the sign-in form). */
    public void clearSession() {
        properties.remove("sessionToken");
        properties.remove("sessionUuid");
    }

    /** Stable per-install offline UUID - generated once and reused, so the same player always gets the
     *  same UUID across launches (matters for playerdata/permissions on an offline-mode server). */
    public String getOrCreateUuid() {
        String uuid = properties.getProperty("uuid");
        if (uuid == null) {
            uuid = UUID.randomUUID()
                .toString()
                .replace("-", "");
            properties.setProperty("uuid", uuid);
        }
        return uuid;
    }

    public Path getInstallDir() {
        return installDir;
    }

    public int getRamMb() {
        try {
            int ramMb = Integer.parseInt(properties.getProperty("ramMb", String.valueOf(DEFAULT_RAM_MB)));
            return Math.max(MIN_RAM_MB, Math.min(MAX_RAM_MB, ramMb));
        } catch (NumberFormatException e) {
            return DEFAULT_RAM_MB;
        }
    }

    public void setRamMb(int ramMb) {
        properties.setProperty("ramMb", String.valueOf(ramMb));
    }

    public float getMusicVolume() {
        try {
            float volume = Float.parseFloat(properties.getProperty("musicVolume", "0.7"));
            return Math.max(0F, Math.min(1F, volume));
        } catch (NumberFormatException e) {
            return 0.7F;
        }
    }

    public void setMusicVolume(float volume) {
        properties.setProperty("musicVolume", String.valueOf(Math.max(0F, Math.min(1F, volume))));
    }
}
