package com.mcfaction.launcher;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.LinearGradientPaint;
import java.awt.Point;
import java.awt.RadialGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.TexturePaint;
import java.awt.Transparency;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Entry point + the whole UI. Deliberately a single class - this launcher does one thing (check for
 * updates, download if needed, sign the player in, launch the game) and doesn't need the ceremony of
 * splitting a small Swing screen across many files.
 *
 * <p>
 * Nobody plays without an account on the website: the main screen comes up under the sign-in card
 * ({@link LoginOverlay}) until a player is signed in, and the pseudo the game is launched with is that
 * account's - it can't be typed anymore. The calls to the site are {@link SiteAuth}'s.
 *
 * <p>
 * Two cards on a CardLayout: {@link #CARD_LOADING} (small window, shown first - only checks whether the
 * launcher app itself is outdated, see {@link #startUpdateSequence()}) and {@link #CARD_MAIN} (the frame
 * is resized up to {@link #MAIN_SIZE} at this point - profile, Jouer, Param&egrave;tres). The game's own
 * files (base install + mod updates) are deliberately NOT checked here - that happens on demand when the
 * player clicks Jouer (see {@link #onPlay()}), same as most other server launchers: open fast, only pay
 * the download cost when actually starting a game.
 *
 * <p>
 * The main card ({@link MainCard}) is the approved "launcher-redesign" mockup artifact reproduced
 * measurement for measurement: it does not use layout managers at all, it places and paints everything
 * from the mockup's own CSS numbers (see {@link Mock}), scaled uniformly to the window. Its nav rail
 * switches the column right of it between that home screen and three pages - Actualit&eacute;s,
 * Boutique, Discord - drawn in the same style and fed by a small JSON file published next to
 * version.json (see {@link #PAGES_URL} and {@link PagesContent}).
 *
 * <p>
 * Undecorated (no native title bar - see {@link #applyRoundedShape} and {@link #enableDragging}), so
 * it draws its own minimize/close buttons and rounded window shape.
 */
public class FuryMcLauncher extends JFrame {

    // Update this on every published release, alongside the corresponding version.json.
    private static final String MANIFEST_URL = "https://raw.githubusercontent.com/GiroudGoaT/furymc-launcher/main/version.json";

    // Bump this alongside the -PlauncherVersion passed to the packageExe Gradle task, and
    // version.json's launcherVersion/launcherJarUrl/launcherJarSha256, whenever the launcher's own code
    // changes (not game content - that's MANIFEST_URL's version/modUrl, unrelated to this). See
    // SelfUpdater: this is the only place that needs a manual "reinstall the .exe" step ever again.
    //
    // 1.4.0: GameLauncher now launches the standalone MCP client (net.minecraft.client.main.Main)
    // instead of the old Forge/LaunchWrapper+FMLTweaker path - see GameLauncher.java's class comment.
    //
    // This was left stuck at "1.4.0" for a long time while version.json's launcherVersion moved on
    // (1.4.4) - since SelfUpdater compares the two unconditionally on every startup, that mismatch made
    // it attempt the self-update jar-swap-and-relaunch dance on literally every single launch, not just
    // once after an actual update. Bump this alongside launcherVersion in version.json from now on.
    //
    // 1.4.20: onPlay() now re-hashes every installed file against a published manifest (see
    // IntegrityChecker) even when the version string already matched, instead of a fake staged delay -
    // this is the actual code change this bump ships. Published as launcher-v1.4.20 directly from a
    // local build without the source ever being committed - see git history (or lack of it) for this
    // area before blindly trusting "the tag matches the code".
    //
    // 1.4.21: sign-in with the website account (SiteAuth, LoginOverlay) is now required to play - see
    // connexion-site.patch's own notes. Bumped past 1.4.20 rather than reusing it since that version
    // was already published (see above).
    private static final String LAUNCHER_VERSION = "1.4.21";

    // What the Actualités / Boutique / Discord pages show, and where the three link pills lead: a small
    // file of our own next to version.json, so that publishing a news item is an edit on GitHub and not
    // a launcher release. Its shape is described on PagesContent. Until the file exists (or whenever it
    // can't be read) the pages simply say so - nothing else depends on it.
    private static final String PAGES_URL = "https://raw.githubusercontent.com/GiroudGoaT/furymc-launcher/main/pages.json";

    private static final Dimension LOADING_SIZE = new Dimension(420, 580);

    // The main screen is the approved mockup, whose window is 1240 x 724.625 CSS px (aspect-ratio
    // 16 / 9.35). MainCard scales every measurement of the mockup by (window width / 1240), so only the
    // width is chosen here and the height follows from the mockup's own ratio - the previous fixed 620px
    // height was squashing it. MAIN_WIDTH = 1240 is the mockup at exactly 100%.
    private static final int MAIN_WIDTH = 1100;
    private static final Dimension MAIN_SIZE =
        new Dimension(MAIN_WIDTH, (int) Math.round(MAIN_WIDTH * Mock.H / Mock.W));

    // Arc size of the rounded window shape for the loading card and the Paramètres dialog (the main
    // card uses the mockup's own border-radius, see transitionToMain).
    private static final int CORNER_RADIUS = 22;

    // However fast the (now much lighter - just a manifest fetch, no game-file download) launcher
    // self-update check finishes, the loading screen stays up at least this long - purely cosmetic (the
    // player asked for a deliberate splash pause here instead of an instant flash between window sizes,
    // see Timer usage in startUpdateSequence).
    private static final int MIN_LOADING_DISPLAY_MS = 5_000;

    private static final String CARD_LOADING = "loading";
    private static final String CARD_MAIN = "main";

    private static final Color GOLD = new Color(0xF0, 0xC8, 0x78);
    // 2026-12 player request: refonte DA "braise/ember" (voir l'artefact mockup approuvé) - remplace
    // l'ancien accent violet (PURPLE_DEEP/PURPLE_DARK) qui jurait avec le fond infernal rouge/orange.
    // Same names and values as the mockup's CSS custom properties (--ember, --ember-bright, --ember-deep,
    // --text, --text-muted, --text-faint, --online).
    private static final Color EMBER = new Color(0xFF, 0x5A, 0x2B);
    private static final Color EMBER_BRIGHT = new Color(0xFF, 0x94, 0x52);
    private static final Color EMBER_DEEP = new Color(0x7E, 0x18, 0x0F);
    private static final Color INK = new Color(0xF4, 0xE8, 0xDC);
    private static final Color INK_DIM = new Color(0xBB, 0x99, 0x8B);
    private static final Color INK_FAINT = new Color(0x8A, 0x6C, 0x62);
    private static final Color ONLINE_GREEN = new Color(0x49, 0xD1, 0x7C);
    private static final Color OFFLINE_RED = new Color(0xD9, 0x4A, 0x4A);
    private static final Color PANEL_DARK = new Color(0x1C, 0x10, 0x0E, 245);

    private static final String TAGLINE_LEAD = "Les flammes ne pardonnent pas.";
    private static final String TAGLINE_REST =
        "Bâtis ta faction, conquiers les claims, survis aux raids — et grave ton nom dans les chaînes de l'Enfer.";

    // What the Jouer button says next to its progress fill while onPlay() runs. The mockup's "Mise à
    // jour en cours" is kept for the one thing it describes - files actually being downloaded.
    private static final String BUSY_CHECKING = "Vérification…";
    private static final String BUSY_UPDATING = "Mise à jour en cours";
    private static final String BUSY_LAUNCHING = "Lancement du jeu…";

    private final LauncherConfig config = new LauncherConfig();
    private final UpdateManager updateManager = new UpdateManager();
    private final IntegrityChecker integrityChecker = new IntegrityChecker();
    private final GameLauncher gameLauncher = new GameLauncher();

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel cardHost = new JPanel(cardLayout);

    private JLabel loadingStatusLabel;
    private JButton retryButton;

    private MainCard mainCard;
    private PlayButton playButton;
    private JTextField pseudoField;
    private RootPanel content;

    // The player's account on the website: who is signed in (null: nobody, the sign-in card is up), and
    // the line that card opens with when there is something to say (an expired session...).
    private final SiteAuth site = new SiteAuth(config.getSiteUrl(), "FuryMcLauncher/" + LAUNCHER_VERSION);
    private volatile SiteAuth.Session session;
    private volatile String signInNotice = "";
    private LoginOverlay loginOverlay;

    // What the status row above the Jouer button currently shows - computed by refreshStatusRow(),
    // painted by MainCard (the row is plain painted text now, not JLabels).
    private String statusPrimary = "";
    private Color statusPrimaryColor = INK_DIM;
    private boolean statusPrimaryStrong;
    private String statusSecondary; // null = no "• N JOUEURS" part
    private Boolean statusDot; // null=checking (ember pulse), true=online (green), false=offline (red)

    private volatile Boolean serverOnline;
    private volatile int playerCount;
    private volatile boolean operationInProgress;
    private volatile String operationText = "";
    private volatile String contentVersion;
    private volatile String serverAddress = "51.255.167.101:25565";
    private ServerStatusPinger statusPinger;

    private MusicPlayer musicPlayer;

    public FuryMcLauncher() {
        super("FuryMc");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setResizable(false);
        setUndecorated(true);
        setIconImage(loadImage("/icon.png"));

        content = new RootPanel(loadImage("/loading-background.png"));
        content.setLayout(new BorderLayout());
        setContentPane(content);
        enableDragging(content);

        cardHost.setOpaque(false);
        cardHost.add(buildLoadingCard(), CARD_LOADING);
        cardHost.add(buildMainCard(), CARD_MAIN);
        content.add(cardHost, BorderLayout.CENTER);
        cardLayout.show(cardHost, CARD_LOADING);

        // Painted on the glass pane (renders above every other component) rather than as part of
        // RootPanel's paintComponent, so nothing opaque can cover it. Loading card only: the main card
        // draws the mockup's own hairline border itself (see MainCard#paintChildren) and hides this one.
        BorderOverlay borderOverlay = new BorderOverlay();
        setGlassPane(borderOverlay);
        borderOverlay.setVisible(true);

        setSize(LOADING_SIZE);
        setLocationRelativeTo(null);
        applyRoundedShape(CORNER_RADIUS);
    }

    /** Lets the player drag the window by any empty area of the background, since there's no title bar
     *  to drag by anymore. */
    private void enableDragging(JPanel dragHandle) {
        Point[] dragOrigin = new Point[1];
        dragHandle.addMouseListener(new MouseAdapter() {

            @Override
            public void mousePressed(MouseEvent e) {
                dragOrigin[0] = e.getPoint();
            }
        });
        dragHandle.addMouseMotionListener(new MouseMotionAdapter() {

            @Override
            public void mouseDragged(MouseEvent e) {
                Point location = getLocation();
                setLocation(location.x + e.getX() - dragOrigin[0].x, location.y + e.getY() - dragOrigin[0].y);
            }
        });
    }

    /** Clips the (undecorated) window to a rounded rectangle - must be reapplied after every setSize,
     *  since the shape is defined in the window's own coordinate space. {@code arc} is the full
     *  width/height of the corner arc, i.e. twice the corner radius. */
    private void applyRoundedShape(double arc) {
        Shape shape = new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), arc, arc);
        setShape(shape);
    }

    private JPanel buildLoadingCard() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;

        JLabel titleLabel = new JLabel("FuryMc");
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 48));
        titleLabel.setForeground(EMBER_BRIGHT);
        gbc.gridy = 0;
        gbc.insets = new Insets(0, 0, 20, 0);
        panel.add(titleLabel, gbc);

        loadingStatusLabel = new JLabel("Recherche de mise à jour...");
        loadingStatusLabel.setForeground(Color.WHITE);
        loadingStatusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        gbc.gridy = 1;
        gbc.insets = new Insets(0, 0, 14, 0);
        panel.add(loadingStatusLabel, gbc);

        retryButton = new StyledButton("Réessayer");
        retryButton.setVisible(false);
        retryButton.addActionListener(e -> startUpdateSequence());
        gbc.gridy = 2;
        panel.add(retryButton, gbc);

        return panel;
    }

    /** The main screen is one custom-painted, absolutely-positioned card (see {@link MainCard}) instead
     *  of the nested BorderLayout/BoxLayout/GridBagLayout panels it used to be: those layout managers were
     *  what made the Swing render drift from the approved mockup (Jouer stretched to the full width, link
     *  pills stretched to squares, logo pushed off the right edge, status dot detached from its text). */
    private JPanel buildMainCard() {
        mainCard = new MainCard();
        refreshStatusRow();
        return mainCard;
    }

    private void openSettings() {
        new SettingsDialog(this, config, musicPlayer, this::openInstallFolder).setVisible(true);
    }

    /** "Launcher v1.4.18 · build v1.3.124" is painted straight from LAUNCHER_VERSION/contentVersion by
     *  MainCard, so refreshing it is just asking the card to redraw. */
    private void refreshVersionLabel() {
        if (mainCard != null) {
            mainCard.refresh();
        }
    }

    /** Status row matches the reference DA exactly: a glowing dot + "SERVEUR EN LIGNE" (green, bold,
     *  letter-spaced) + a faint separator + "N JOUEURS" - fed by a real Server List Ping against the actual
     *  game server (see ServerStatusPinger/startServerStatusPinger), not a fabricated player count. While
     *  onPlay()'s update/download flow is running (or on error), this same row temporarily shows that
     *  operational status instead (see setOperationStatus/clearOperationStatus) - the reference DA has no
     *  separate slot for "Vérification des mises à jour..." style messages, so this one does double duty
     *  rather than adding a line that doesn't exist in the approved mockup.
     *
     *  <p>
     *  Recomputes the row from the current (operationInProgress/operationText) or
     *  (serverOnline/playerCount) state - called after any of those change. The ping callback runs
     *  off-EDT (see startServerStatusPinger) and bounces here through invokeLater, so this itself must
     *  only ever be invoked already on the EDT. */
    private void refreshStatusRow() {
        Boolean online = serverOnline;
        if (operationInProgress) {
            statusPrimary = operationText.toUpperCase();
            statusPrimaryColor = INK_DIM;
            statusPrimaryStrong = false;
            statusSecondary = null;
            statusDot = null;
        } else if (online == null) {
            statusPrimary = "CONNEXION AU SERVEUR...";
            statusPrimaryColor = INK_DIM;
            statusPrimaryStrong = false;
            statusSecondary = null;
            statusDot = null;
        } else if (online) {
            statusPrimary = "SERVEUR EN LIGNE";
            statusPrimaryColor = ONLINE_GREEN;
            statusPrimaryStrong = true;
            statusSecondary = playerCount + (playerCount == 1 ? " JOUEUR" : " JOUEURS");
            statusDot = Boolean.TRUE;
        } else {
            statusPrimary = "SERVEUR HORS LIGNE";
            statusPrimaryColor = OFFLINE_RED;
            statusPrimaryStrong = true;
            statusSecondary = null;
            statusDot = Boolean.FALSE;
        }
        if (mainCard != null) {
            mainCard.refresh();
        }
    }

    /** Sets the status row to a transient operational message (download/update progress, or an error) -
     *  see refreshStatusRow's javadoc for why this reuses the server-status row's slot. Must be called on
     *  the EDT (every existing call site already is - see onPlay()/openInstallFolder()). */
    private void setOperationStatus(String text) {
        operationInProgress = true;
        operationText = text;
        refreshStatusRow();
    }

    private void clearOperationStatus() {
        operationInProgress = false;
        refreshStatusRow();
    }

    /** Minecraft Server List Ping against the real game server (manifest's serverAddress once a manifest
     *  has been fetched, else the known production address as a fallback) - real player count, never a
     *  fabricated one. Runs on its own daemon thread, re-pinging every 30s; failures just mark the server
     *  offline rather than crashing or retrying aggressively. */
    private void startServerStatusPinger() {
        statusPinger = new ServerStatusPinger(() -> serverAddress);
        statusPinger.start((online, count) -> SwingUtilities.invokeLater(() -> {
            serverOnline = online;
            playerCount = Math.max(0, count);
            if (!operationInProgress) {
                refreshStatusRow();
            }
        }));
    }

    /** Run once at startup, off the event thread (it waits on the network): is the session kept from
     *  last time still good? Leaves {@link #session} set if so, and otherwise {@link #signInNotice} with
     *  what the sign-in card should open on.
     *
     *  <p>
     *  A site that can't be reached is not a reason to ask for the password again: the kept session is
     *  used as it is, and the game server - which checks it with the site anyway - has the last word. */
    private void restoreSession() {
        String token = config.getSessionToken();
        if (token.isEmpty()) {
            return;
        }
        SiteAuth.Result result = site.verify(token);
        switch (result.status) {
            case OK:
                if (!SiteAuth.playable(result.session.username)) {
                    config.clearSession();
                    config.save();
                    signInNotice = SiteAuth.MSG_BAD_NAME;
                    break;
                }
                session = result.session;
                config.setSession(result.session.username, result.session.uuid, token);
                config.save();
                break;
            case UNREACHABLE:
                if (!config.getUsername()
                    .isEmpty()) {
                    String uuid = config.getSessionUuid();
                    session = new SiteAuth.Session(
                        0,
                        config.getUsername(),
                        uuid.isEmpty() ? SiteAuth.gameUuid("", config.getUsername()) : uuid,
                        token);
                }
                break;
            default:
                config.clearSession();
                config.save();
                signInNotice = result.message;
        }
    }

    /** The sign-in card's own way out: {@code account} is who the player now is. With {@code keep}
     *  ("Rester connecté") the session's token is written to launcher.properties for the next launch;
     *  without, it lives as long as this window. */
    private void signedIn(SiteAuth.Session account, boolean keep) {
        session = account;
        signInNotice = "";
        config.setKeepSession(keep);
        if (keep) {
            config.setSession(account.username, account.uuid, account.token);
        } else {
            config.clearSession();
            config.setUsername(account.username);
        }
        config.save();
        loginOverlay.dismiss();
        mainCard.sessionChanged();
        playButton.requestFocusInWindow();
    }

    /** The glyph at the end of the profile pill: back to the sign-in card. The token is cancelled on
     *  the site too, in the background - best effort, it is forgotten here whatever the site says. */
    private void signOut() {
        SiteAuth.Session account = session;
        if (account == null || !playButton.isEnabled()) {
            // (not while Jouer is at work: the game about to start needs the session)
            return;
        }
        session = null;
        config.clearSession();
        config.save();
        Thread goodbye = new Thread(() -> site.logout(account.token), "furymc-logout");
        goodbye.setDaemon(true);
        goodbye.start();
        mainCard.sessionChanged();
        showSignIn();
    }

    /** Puts the sign-in card over the main screen (see {@link LoginOverlay}). */
    private void showSignIn() {
        if (loginOverlay == null) {
            loginOverlay = new LoginOverlay();
            getLayeredPane().add(loginOverlay, JLayeredPane.MODAL_LAYER);
        }
        loginOverlay.open(signInNotice);
        signInNotice = "";
    }

    /** Opens the install directory in the OS file browser - creates it first if this is a brand new
     *  install that hasn't downloaded anything yet, so the folder actually exists to open. Called from
     *  the "Ouvrir le dossier d'installation" button inside SettingsDialog now (see openSettings()). */
    private void openInstallFolder() {
        try {
            Path installDir = config.getInstallDir();
            Files.createDirectories(installDir);
            Desktop.getDesktop()
                .open(installDir.toFile());
        } catch (Exception e) {
            setOperationStatus("Erreur : " + e.getMessage());
        }
    }

    /** Checks for game-file updates (base install + mod), downloads whatever's missing/outdated, then
     *  launches - all triggered by the Jouer click itself rather than eagerly at startup (see class
     *  javadoc). The status row above the button + the button's own progress fill double as the display
     *  for both the update check and any download, then finally the actual game launch. When the install is already
     *  current there's no real download to show progress for, so a brief simulated check runs instead
     *  (see {@link #simulateUpToDateCheck}) - otherwise the button would jump straight to "Lancement du
     *  jeu..." with no visible feedback at all, which reads as broken rather than fast. */
    private void onPlay() {
        SiteAuth.Session account = session;
        if (account == null) {
            // Nobody signed in: the sign-in card is over this button, there's no way to get here - but
            // the game is never started without an account, whatever the way.
            return;
        }
        String username = account.username;

        playButton.setEnabled(false);
        playButton.setBusyLabel(BUSY_CHECKING);
        playButton.setDownloading(true);
        playButton.setProgress(0);
        setOperationStatus("Vérification des mises à jour...");

        new SwingWorker<Void, ProgressUpdate>() {

            @Override
            protected Void doInBackground() throws Exception {
                Path installDir = config.getInstallDir();
                VersionManifest manifest = updateManager.fetchManifest(MANIFEST_URL);
                rememberManifest(manifest);
                boolean updated = false;

                if (updateManager.needsBaseUpdate(installDir, manifest)) {
                    updated = true;
                    publish(
                        new ProgressUpdate(
                            0,
                            "Téléchargement des fichiers du jeu (première installation)...",
                            BUSY_UPDATING));
                    updateManager.downloadAndInstallBase(
                        installDir,
                        manifest,
                        (percent, status) -> publish(new ProgressUpdate(percent, status)));
                } else if (reinstallIfTampered(
                    installDir,
                    manifest.getBaseManifestUrl(),
                    manifest.getBaseManifestSha256(),
                    this::publish,
                    () -> updateManager.downloadAndInstallBase(
                        installDir,
                        manifest,
                        (percent, status) -> publish(new ProgressUpdate(percent, status))))) {
                    updated = true;
                }

                if (updateManager.needsModUpdate(installDir, manifest)) {
                    updated = true;
                    publish(new ProgressUpdate(0, "Téléchargement de la mise à jour...", BUSY_UPDATING));
                    updateManager.downloadAndInstallMod(
                        installDir,
                        manifest,
                        (percent, status) -> publish(new ProgressUpdate(percent, status)));
                } else if (reinstallIfTampered(
                    installDir,
                    manifest.getModManifestUrl(),
                    manifest.getModManifestSha256(),
                    this::publish,
                    () -> updateManager.downloadAndInstallMod(
                        installDir,
                        manifest,
                        (percent, status) -> publish(new ProgressUpdate(percent, status))))) {
                    updated = true;
                }

                if (!updated) {
                    publish(new ProgressUpdate(100, "Jeu à jour !"));
                }

                publish(new ProgressUpdate(100, "Lancement du jeu...", BUSY_LAUNCHING));
                // GameLauncher#launch calls cleanStaleLayout itself right before building the process -
                // no need to also call it here.
                gameLauncher.launch(installDir, username, account.uuid, config.getRamMb(), account.token);
                return null;
            }

            @Override
            protected void process(List<ProgressUpdate> chunks) {
                ProgressUpdate last = chunks.get(chunks.size() - 1);
                setOperationStatus(last.status);
                if (last.percent >= 0) {
                    playButton.setProgress(last.percent);
                }
                for (ProgressUpdate chunk : chunks) {
                    if (chunk.buttonLabel != null) {
                        playButton.setBusyLabel(chunk.buttonLabel);
                    }
                }
            }

            @Override
            protected void done() {
                try {
                    get();
                    // The game runs as its own detached process (see GameLauncher#launch) - it doesn't
                    // need this window anymore, so close it instead of leaving it sitting behind the game.
                    //
                    // Stopping the music thread and disposing the window isn't enough to actually end
                    // the launcher process - the Java Sound engine can leave its own non-daemon thread
                    // running behind the SourceDataLine, which keeps the JVM (and the music) alive
                    // indefinitely even after every Swing window is gone (previously the only way to
                    // silence it was to reboot). Explicitly stop the player, then force the whole
                    // process to exit instead of relying on implicit JVM shutdown.
                    if (musicPlayer != null) {
                        musicPlayer.stop();
                    }
                    dispose();
                    System.exit(0);
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    setOperationStatus("Erreur : " + cause.getMessage());
                    playButton.setDownloading(false);
                    playButton.setEnabled(true);
                }
            }
        }.execute();
    }

    /**
     * When the version string already matches (so {@code needsBaseUpdate}/{@code needsModUpdate} saw no
     * reason to redownload), this is the real check that used to be faked by a staged sleep: re-hash
     * every file the track's manifest lists and, the moment any one of them is missing or doesn't match,
     * fall back to the exact same download+extract path a version bump would have taken - a replaced
     * furymc-client.jar (or any other shipped file) gets silently put back, not just reported. Returns
     * false (nothing to do) when the manifest isn't published yet, matching how an older/incomplete
     * version.json already degrades gracefully elsewhere in this class.
     */
    private boolean reinstallIfTampered(Path installDir, String manifestUrl, String manifestSha256,
        java.util.function.Consumer<ProgressUpdate> publish, Runnable reinstall) {
        String manifestText = updateManager.fetchFileManifest(manifestUrl, manifestSha256);
        if (manifestText == null) {
            return false;
        }
        publish.accept(new ProgressUpdate(0, "Contrôle de l'intégrité des fichiers...", BUSY_CHECKING));
        List<IntegrityChecker.Mismatch> bad = integrityChecker.verify(
            installDir,
            manifestText,
            (percent, status) -> publish.accept(new ProgressUpdate(percent, status)));
        if (bad.isEmpty()) {
            return false;
        }
        publish.accept(
            new ProgressUpdate(
                0,
                bad.size() + " fichier(s) manquant(s) ou modifié(s) détecté(s) - réinstallation...",
                BUSY_UPDATING));
        reinstall.run();
        return true;
    }

    /** One (percent, status) tick published from onPlay's SwingWorker - percent is -1 for steps whose
     *  size isn't known ahead of time (see {@link ProgressListener}), in which case the bar just holds
     *  its last value while the status text still updates. buttonLabel, when not null, also changes what
     *  the Jouer button itself says from this tick on (see the BUSY_* constants). */
    private static final class ProgressUpdate {

        final int percent;
        final String status;
        final String buttonLabel;

        ProgressUpdate(int percent, String status) {
            this(percent, status, null);
        }

        ProgressUpdate(int percent, String status, String buttonLabel) {
            this.percent = percent;
            this.status = status;
            this.buttonLabel = buttonLabel;
        }
    }

    /** Runs once at startup: only checks whether the launcher app itself is outdated and, if so,
     *  downloads + applies the update and relaunches (see SelfUpdater) - it deliberately does NOT touch
     *  the game's own files here any more, see class javadoc. The loading card stays up for at least
     *  MIN_LOADING_DISPLAY_MS purely so the transition to the main card doesn't flash instantly. */
    private void startUpdateSequence() {
        retryButton.setVisible(false);
        loadingStatusLabel.setText("Vérification du launcher...");
        long startedAt = System.currentTimeMillis();

        new SwingWorker<Boolean, Void>() {

            @Override
            protected Boolean doInBackground() throws Exception {
                VersionManifest manifest = updateManager.fetchManifest(MANIFEST_URL);
                rememberManifest(manifest);
                if (new SelfUpdater().checkAndApply(LAUNCHER_VERSION, manifest)) {
                    // A relaunch is already in flight via SelfUpdater's helper script.
                    return null;
                }
                // While the loading card is up anyway: is the player still signed in from last time?
                restoreSession();
                return true;
            }

            @Override
            protected void done() {
                try {
                    Boolean result = get();
                    if (result == null) {
                        // Self-update relaunch in flight - just wait to be replaced, don't touch the UI.
                        return;
                    }
                    long remaining = MIN_LOADING_DISPLAY_MS - (System.currentTimeMillis() - startedAt);
                    Timer timer = new Timer((int) Math.max(0, remaining), e -> beginTransitionToMain());
                    timer.setRepeats(false);
                    timer.start();
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    loadingStatusLabel.setText("Erreur : " + cause.getMessage());
                    retryButton.setVisible(true);
                }
            }
        }.execute();
    }

    private void transitionToMain() {
        cardLayout.show(cardHost, CARD_MAIN);
        // MainCard paints its own (darkened, vignetted) backdrop and its own hairline window border, so
        // neither RootPanel's stretched image nor the loading card's gold border must show through here.
        content.setBackgroundImage(null);
        getGlassPane().setVisible(false);
        setSize(MAIN_SIZE);
        setLocationRelativeTo(null);
        applyRoundedShape(2 * Mock.RADIUS * MAIN_SIZE.width / Mock.W);
        mainCard.start();
        startBackgroundMusic();
        startServerStatusPinger();
        refreshPages(false);
        mainCard.sessionChanged();
        if (session == null) {
            showSignIn();
        }
    }

    /** Captures the two bits of real info this manifest carries that the UI cares about beyond updating
     *  (see rememberManifest's callers: startUpdateSequence's startup check, and onPlay's own fetch) -
     *  the real server address to ping (see ServerStatusPinger) and the real deployed content version
     *  (see refreshVersionLabel) - instead of a fabricated/hardcoded "build vX.Y.Z". Runs on whichever
     *  background thread fetched the manifest, so the version-label refresh is bounced to the EDT. */
    private void rememberManifest(VersionManifest manifest) {
        String address = manifest.getServerAddress();
        if (address != null && !address.isBlank()) {
            serverAddress = address;
        }
        String version = manifest.getVersion();
        if (version != null && !version.isBlank() && !version.equals(contentVersion)) {
            contentVersion = version;
            SwingUtilities.invokeLater(this::refreshVersionLabel);
        }
    }

    // How much getOpacity() moves per fade tick - 10 ticks at FADE_TICK_MS each to cross the full
    // 0..1 range, in either direction.
    private static final float FADE_STEP = 0.1F;
    private static final int FADE_TICK_MS = 15;

    /** Softens the loading→main card switch instead of an instant resize+content swap, which reads as an
     *  abrupt flash: shows one last status line, holds it just long enough to read, then fades the whole
     *  window out, swaps to the main card while invisible, and fades back in. */
    private void beginTransitionToMain() {
        loadingStatusLabel.setText("Lancement du launcher...");
        // Use this pause to get the main card's artwork loaded and its layers pre-rendered - queued, so
        // the line above gets painted first (see MainCard#prepare).
        SwingUtilities.invokeLater(mainCard::prepare);
        Timer holdTimer = new Timer(500, e -> fadeOutThenSwitch());
        holdTimer.setRepeats(false);
        holdTimer.start();
    }

    private void fadeOutThenSwitch() {
        if (!isWindowTranslucencySupported()) {
            // Some platform/driver combos don't support window translucency at all - fall back to the
            // old instant switch rather than risk an UnsupportedOperationException from setOpacity.
            transitionToMain();
            return;
        }
        Timer fadeOutTimer = new Timer(FADE_TICK_MS, null);
        fadeOutTimer.addActionListener(e -> {
            float opacity = getOpacity() - FADE_STEP;
            if (opacity <= 0F) {
                ((Timer) e.getSource()).stop();
                setOpacity(0F);
                transitionToMain();
                fadeIn();
            } else {
                setOpacity(opacity);
            }
        });
        fadeOutTimer.start();
    }

    private void fadeIn() {
        Timer fadeInTimer = new Timer(FADE_TICK_MS, null);
        fadeInTimer.addActionListener(e -> {
            float opacity = getOpacity() + FADE_STEP;
            if (opacity >= 1F) {
                ((Timer) e.getSource()).stop();
                setOpacity(1F);
            } else {
                setOpacity(opacity);
            }
        });
        fadeInTimer.start();
    }

    private boolean isWindowTranslucencySupported() {
        java.awt.GraphicsConfiguration gc = getGraphicsConfiguration();
        return gc != null && gc.getDevice()
            .isWindowTranslucencySupported(java.awt.GraphicsDevice.WindowTranslucency.TRANSLUCENT);
    }

    /** Loads the whole track into memory once and streams it in small chunks for the lifetime of the
     *  process (see {@link MusicPlayer}) - a javax.sound.sampled.Clip's MASTER_GAIN control only affects
     *  audio not yet handed off to the OS, and with an entire 2-minute track queued at once that made
     *  volume changes audibly lag behind the slider. Streaming in small chunks and applying gain in
     *  software per-chunk keeps that lag down to one chunk's worth of audio. */
    private void startBackgroundMusic() {
        try (AudioInputStream audioIn = AudioSystem.getAudioInputStream(getClass().getResource("/music.wav"))) {
            byte[] pcm = audioIn.readAllBytes();
            musicPlayer = new MusicPlayer(pcm, audioIn.getFormat(), config.getMusicVolume());
            musicPlayer.start();
        } catch (Exception e) {
            // No music is a cosmetic loss, not worth failing the launcher over.
        }
    }

    private static Image loadImage(String resourcePath) {
        try (InputStream in = FuryMcLauncher.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new LauncherException("Missing bundled resource: " + resourcePath);
            }
            return ImageIO.read(in);
        } catch (IOException e) {
            throw new LauncherException("Could not load image " + resourcePath, e);
        }
    }

    /** Paints the loading card's background image scaled to fill the window. The main card covers the
     *  whole window with its own backdrop (see {@link MainCard}), so {@code background} is cleared to
     *  null once it takes over - nothing is drawn (or needlessly rescaled on every repaint) underneath. */
    private static class RootPanel extends JPanel {

        private Image background;

        RootPanel(Image background) {
            this.background = background;
        }

        void setBackgroundImage(Image background) {
            this.background = background;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (background == null) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            Shape clip = new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), CORNER_RADIUS, CORNER_RADIUS);
            g2.setClip(clip);
            g2.drawImage(background, 0, 0, getWidth(), getHeight(), null);
            g2.setClip(null);
            g2.dispose();
        }
    }

    /** Draws the same gradient window-edge stroke RootPanel used to draw itself - moved onto the glass
     *  pane (see constructor) so it paints last, above every other component including opaque ones like
     *  the sidebar, instead of being drawn first and then covered up. contains() always returns false so
     *  this never intercepts a mouse event meant for whatever's underneath - it's paint-only. */
    private static class BorderOverlay extends JComponent {

        BorderOverlay() {
            setOpaque(false);
        }

        @Override
        public boolean contains(int x, int y) {
            return false;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            g2.setStroke(new BasicStroke(3F));
            g2.setPaint(
                new java.awt.GradientPaint(0, 0, GOLD, getWidth(), getHeight(), EMBER_DEEP));
            g2.draw(
                new RoundRectangle2D.Double(1.5, 1.5, getWidth() - 3, getHeight() - 3, CORNER_RADIUS, CORNER_RADIUS));
            g2.dispose();
        }
    }

    // =============================================================================================
    //  Main screen - the approved mockup artifact, reproduced measurement for measurement
    // =============================================================================================

    /** Measurements of the approved "launcher-redesign" mockup artifact, in its own CSS pixels, relative
     *  to the top-left corner of its {@code .window} (1240 x 724.625, border included). They were read
     *  from the browser's own layout of that artifact, and the CSS rule each one comes from is noted next
     *  to it. {@link MainCard} multiplies all of them by one factor (window width / {@link #W}), which is
     *  what keeps every proportion of the Swing screen identical to the mockup's. */
    private static final class Mock {

        static final double W = 1240;
        static final double H = 724.625; // .window { aspect-ratio: 16 / 9.35 }
        static final double RADIUS = 16; // .window { border-radius: 16px }

        // Everything inside the window is positioned in the box left by its 1px border.
        static final double IN_X = 1;
        static final double IN_Y = 1;
        static final double IN_W = 1238;
        static final double IN_H = 722.625;

        // .topbar { height: 9.5%; padding: 0 20px }
        static final double BRAND_X = 21;
        static final double BRAND_Y = 22.313;
        static final double BRAND_MARK = 26; // .brand-mark { width: 26px; height: 26px }
        static final double BRAND_GAP = 9; // .brand { gap: 9px }
        static final double BRAND_BASELINE_1 = 31.313; // .brand-words { font-size: 12.5px; line-height: 1.12 }
        static final double BRAND_BASELINE_2 = 45.313;
        static final double PILL_Y = 15.313; // .profile-pill, 40px tall, centered in the top bar
        static final double PILL_H = 40;
        static final double NAME_X = 42; // .profile-name: after border + padding 6 + avatar 26 + gap 9
        static final double NAME_BASELINE = 24;
        static final double NAME_MAX = 190; // not in the mockup: a pill can't grow forever
        static final double ICON_Y = 27.313; // .winctl .icon-btn { width: 16px; height: 16px }
        static final double ICON = 16;
        static final double WINCTL_W = 76; // .winctl { gap: 14px }: 3 icons + 2 gaps
        static final double BELL_X = 1143;
        static final double MINIMIZE_X = 1173;
        static final double CLOSE_X = 1203;

        // .sidebar { top: 9.5%; width: 6.2%; padding: 18px 0 } .nav-group { gap: 14px }
        static final double SIDEBAR_X = 1;
        static final double SIDEBAR_Y = 69.641;
        static final double SIDEBAR_W = 76.75;
        static final double SIDEBAR_H = 653.984;
        static final double NAV_X = 19.875;
        static final double NAV = 38; // .nav-item { width: 38px; height: 38px; border-radius: 11px }
        static final double NAV_ICON = 19; // .nav-item svg { width: 19px; height: 19px }
        static final double[] NAV_Y = {87.641, 139.641, 191.641, 243.641, 663.625}; // last one: .nav-gear

        // .content { top: 9.5%; width: 47%; padding: 0 4.2% 4% 2% } - one column, centered both ways
        static final double CONTENT_CX = 934.453;
        static final double CONTENT_CY = 371.873;
        static final double LOGO_W = 420; // .logo-wrap { max-width: 420px }
        static final double LOGO_GAP = 8; // .logo-wrap { margin-bottom: 2px } + .links { margin-top: 6px }
        static final double LINK_H = 38; // .link-btn { padding: 9px 18px; border: 1px; border-radius: 9px }
        static final double LINK_PAD = 19;
        static final double LINK_GAP = 10; // .links { gap: 10px }
        static final double LINK_RADIUS = 9;
        static final double LINK_BASELINE = 23;
        static final double LINKS_GAP_BELOW = 16; // .links { margin-bottom: 16px }
        static final double TAGLINE_W = 340; // .tagline { max-width: 340px; font-size: 14.5px; line-height: 1.55 }
        static final double TAGLINE_LINE = 22.475;
        static final double TAGLINE_BASELINE = 15;

        // .bottom-bar { left: 6.2%; right: 47%; padding: 0 26px 22px 26px; gap: 10px }
        static final double BAR_X = 103.75;
        static final double BAR_RIGHT = 631.141;
        static final double STATUS_DOT_Y = 604.125; // .status-dot { width: 8px; height: 8px }
        static final double STATUS_DOT = 8;
        static final double STATUS_GAP = 8; // .status-row { gap: 8px }
        static final double STATUS_BASELINE = 611.625;
        static final double STATUS_SEP_BASELINE = 611.125;
        static final double PLAY_Y = 625.625; // .play-btn { width: min(100%, 300px); height: 52px }
        static final double PLAY_W = 300;
        static final double PLAY_H = 52;
        static final double PLAY_RADIUS = 10;
        static final double VERSION_BASELINE = 697.625;

        private Mock() {}
    }

    /** The mockup's two typefaces, bundled as resources (src/main/resources/fonts/). Loaded on first use
     *  rather than in FuryMcLauncher's own static initializer, so nothing font-related runs before
     *  main() has had the chance to set up AWT. If a file is missing or can't be read the screen still
     *  comes up, just with Segoe UI in its place. */
    private static final class Fonts {

        static final Font CINZEL_800 = load("/fonts/Cinzel-ExtraBold.ttf", Font.BOLD);
        static final Font RAJDHANI_500 = load("/fonts/Rajdhani-Medium.ttf", Font.PLAIN);
        static final Font RAJDHANI_600 = load("/fonts/Rajdhani-SemiBold.ttf", Font.BOLD);
        static final Font RAJDHANI_700 = load("/fonts/Rajdhani-Bold.ttf", Font.BOLD);

        private Fonts() {}

        private static Font load(String resourcePath, int fallbackStyle) {
            try (InputStream in = FuryMcLauncher.class.getResourceAsStream(resourcePath)) {
                if (in != null) {
                    return Font.createFont(Font.TRUETYPE_FONT, in);
                }
            } catch (Throwable t) {
                // Same reasoning as MusicPlayer.run(): a typeface is a cosmetic loss, never a reason to
                // fail the launcher - fall through to the system font.
            }
            return new Font("Segoe UI", fallbackStyle, 1);
        }
    }

    /** A piece of text turned into vector outlines, with its baseline on y = 0 and starting at x = 0.
     *  Filling outlines (rather than drawString) is what lets the text sit on the exact sub-pixel
     *  positions the browser gives it in the mockup, at any window scale - Java2D otherwise snaps every
     *  glyph to a whole pixel, which visibly breaks the wide letter-spacing of the status row. */
    private static final class Label {

        final Shape outline;
        final double width; // advance, CSS-style: letter-spacing counted after every glyph, last included
        final double inkPerEdge; // area of the glyphs / length of their contours (see draw)

        Label(Shape outline, double width) {
            this.outline = outline;
            this.width = width;
            double area = 0;
            double length = 0;
            double startX = 0;
            double startY = 0;
            double x = 0;
            double y = 0;
            double[] point = new double[6];
            for (PathIterator contour = outline.getPathIterator(null, 0.02); !contour.isDone(); contour.next()) {
                int segment = contour.currentSegment(point);
                double toX = segment == PathIterator.SEG_CLOSE ? startX : point[0];
                double toY = segment == PathIterator.SEG_CLOSE ? startY : point[1];
                if (segment == PathIterator.SEG_MOVETO) {
                    startX = toX;
                    startY = toY;
                } else {
                    area += x * toY - toX * y;
                    length += Math.hypot(toX - x, toY - y);
                }
                x = toX;
                y = toY;
            }
            this.inkPerEdge = length == 0 ? 0 : Math.abs(area) / 2 / length;
        }
    }

    private static final FontRenderContext LABEL_CONTEXT = new FontRenderContext(null, true, true);
    private static final Map<String, Label> LABELS = new HashMap<>();

    // See draw(): how much ink bright text is short of compared to the browser, and how wide (device
    // px) the halo that makes it up is.
    private static final double TEXT_BOOST = 0.10;
    private static final double TEXT_BOOST_WIDTH = 0.5;

    private static Label label(String text, Font font, double letterSpacing) {
        return label(text, font, letterSpacing, null);
    }

    /** {@code letterSpacing} is in px, like the computed CSS value. {@code kerning}, when given, is the
     *  pair kerning after each glyph in em - only the two Cinzel brand words need it, and spelling their
     *  three pairs out avoids pulling in the whole text-layout engine for them. Only ever called on the
     *  EDT (painting and layout), hence the plain HashMap. */
    private static Label label(String text, Font font, double letterSpacing, double[] kerning) {
        String key = font.getFontName() + '/' + font.getSize2D() + '/' + letterSpacing + '/' + text;
        Label label = LABELS.get(key);
        if (label == null) {
            GlyphVector glyphs = font.createGlyphVector(LABEL_CONTEXT, text);
            int count = glyphs.getNumGlyphs();
            double shift = 0;
            for (int i = 1; i <= count; i++) {
                shift += letterSpacing;
                if (kerning != null && i <= kerning.length) {
                    shift += kerning[i - 1] * font.getSize2D();
                }
                Point2D position = glyphs.getGlyphPosition(i);
                glyphs.setGlyphPosition(i, new Point2D.Double(position.getX() + shift, position.getY()));
            }
            label = new Label(glyphs.getOutline(), glyphs.getGlyphPosition(count).getX());
            if (LABELS.size() > 300) {
                // Progress messages ("... 12%", "... 13%") would otherwise pile up here forever.
                LABELS.clear();
            }
            LABELS.put(key, label);
        }
        return label;
    }

    /** Paints a label at x, with its baseline snapped to the device-pixel grid (see {@link #snap}) -
     *  horizontally the text keeps its exact sub-pixel position, like in a browser. */
    private static void draw(Graphics2D g2, Label label, double x, double baseline, Color color) {
        AffineTransform saved = g2.getTransform();
        double k = saved.getScaleY();
        g2.translate(x, snap(baseline, k));
        g2.setColor(color);
        g2.fill(label.outline);
        if (0.299 * color.getRed() + 0.587 * color.getGreen() + 0.114 * color.getBlue() > 200) {
            // Browsers render light text on a dark background a touch heavier than its bare outline
            // (their antialiasing is contrast-corrected, Java2D's is not): measured against the mockup,
            // near-white labels came out 5 to 9% short of ink, colored and dim ones spot on. A faint
            // sub-pixel halo around the bright ones makes up the difference - its opacity worked out so
            // that it adds the same share of ink whatever the typeface's stroke thickness.
            double halo = TEXT_BOOST_WIDTH / k;
            double opacity = Math.min(0.5, TEXT_BOOST * label.inkPerEdge / (halo / 2));
            g2.setColor(alpha(color, color.getAlpha() / 255.0 * opacity));
            g2.setStroke(new BasicStroke((float) halo));
            g2.draw(label.outline);
        }
        g2.setTransform(saved);
    }

    /** One same-style stretch of text on a line of the tagline. */
    private static final class Run {

        final Label label;
        final Color color;

        Run(Label label, Color color) {
            this.label = label;
            this.color = color;
        }
    }

    private static void hints(Graphics2D g2) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        // Without this Java2D nudges every outline onto the pixel grid, which is exactly the half-pixel
        // drift this screen is trying not to have.
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    /** Rounded rectangle from a CSS-style corner radius (RoundRectangle2D wants the arc's full size). */
    private static RoundRectangle2D.Double rr(double x, double y, double w, double h, double radius) {
        return new RoundRectangle2D.Double(x, y, w, h, 2 * radius, 2 * radius);
    }

    private static RoundRectangle2D.Double rr(Rectangle2D box, double radius) {
        return rr(box.getX(), box.getY(), box.getWidth(), box.getHeight(), radius);
    }

    /** A mockup coordinate moved onto the nearest device-pixel boundary, {@code k} being device pixels
     *  per mockup px. Browsers do this to the edges of every box they paint; it's what keeps a border one
     *  crisp pixel wide, instead of a blur spread over two, when the window isn't shown at exactly 100%
     *  (and it never is here: 1100/1240, times whatever scaling Windows applies). */
    private static double snap(double v, double k) {
        return Math.floor(v * k + 0.5) / k;
    }

    /** The CSS box (x, y, w, h) with all four edges snapped - what its background and border cover. */
    private static Rectangle2D.Double snapBox(double x, double y, double w, double h, double k) {
        double left = snap(x, k);
        double top = snap(y, k);
        return new Rectangle2D.Double(left, top, snap(x + w, k) - left, snap(y + h, k) - top);
    }

    /** A CSS 1px border as it ends up on screen: a whole number of device pixels, never less than one. */
    private static double hairline(double k) {
        return Math.max(1, Math.floor(k + 1e-9)) / k;
    }

    /** CSS border of a rounded box: a band {@code width} thick just inside its edge. */
    private static void border(Graphics2D g2, Rectangle2D box, double radius, double width, Color color) {
        g2.setColor(color);
        g2.setStroke(new BasicStroke((float) width));
        g2.draw(
            rr(
                box.getX() + width / 2,
                box.getY() + width / 2,
                box.getWidth() - width,
                box.getHeight() - width,
                radius - width / 2));
    }

    private static Color alpha(Color color, double opacity) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), (int) Math.round(255 * opacity));
    }

    /** CSS {@code linear-gradient(<angle>deg, ...)} over {@code box}: 0deg points up, 90deg right, and
     *  the gradient line is as long as it takes for the first/last stop to reach the box's corners. */
    private static LinearGradientPaint cssGradient(Rectangle2D box, double degrees, float[] stops, Color[] colors) {
        double angle = Math.toRadians(degrees);
        double dx = Math.sin(angle);
        double dy = -Math.cos(angle);
        double half = (Math.abs(box.getWidth() * dx) + Math.abs(box.getHeight() * dy)) / 2;
        Point2D start = new Point2D.Double(box.getCenterX() - dx * half, box.getCenterY() - dy * half);
        Point2D end = new Point2D.Double(box.getCenterX() + dx * half, box.getCenterY() + dy * half);
        return new LinearGradientPaint(start, end, stops, colors);
    }

    /** Strokes one of the mockup's 24x24 icons into a {@code size} px box at (x, y) - {@code strokeWidth}
     *  is the SVG's own stroke-width, in its 24x24 units. */
    private static void strokeIcon(Graphics2D g2, Shape icon, double x, double y, double size, double strokeWidth,
        Color color, boolean roundJoins) {
        AffineTransform saved = iconSpace(g2, x, y, size);
        g2.setStroke(
            new BasicStroke(
                (float) strokeWidth,
                BasicStroke.CAP_ROUND,
                roundJoins ? BasicStroke.JOIN_ROUND : BasicStroke.JOIN_MITER,
                4F));
        g2.setColor(color);
        g2.draw(icon);
        g2.setTransform(saved);
    }

    /** Switches g2 to the 24x24 coordinates of an icon shown {@code size} px big at (x, y) - its corner
     *  snapped to the device-pixel grid, like the box of an inline svg - and returns the transform to
     *  restore afterwards. */
    private static AffineTransform iconSpace(Graphics2D g2, double x, double y, double size) {
        AffineTransform saved = g2.getTransform();
        g2.translate(snap(x, saved.getScaleX()), snap(y, saved.getScaleY()));
        g2.scale(size / 24, size / 24);
        return saved;
    }

    private enum NavGlyph {
        HOME,
        NEWS,
        SHOP,
        CHAT,
        GEAR
    }

    /** The mockup's inline SVG icons (Feather set, 24x24 viewBox), path data copied verbatim - drawing
     *  the same curves is the only way to get the same icons, the earlier hand-approximated shapes were
     *  one of the visible differences with the mockup. */
    private static final class Icons {

        static final Shape FLAME = Svg.path(
            "M12 2c1.2 2 1.6 3.4.6 4.8C14 7 15 5.6 14.8 3.6 17.4 6 18 9 16.6 11.6c1.4-.2 2.2-1 2.6-2.2.9 2 .6 4.6-1.4"
                + " 6.6-2.6 2.6-6.8 2.6-9.4 0-2.4-2.4-2.6-5.6-.6-8.2.4 1 1.2 1.6 2.2 1.8C9 7 8.6 4 12 2z");
        static final Shape LOGOUT = Svg.path("M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9");
        static final Shape BELL = Svg.path("M18 8a6 6 0 1 0-12 0c0 7-3 9-3 9h18s-3-2-3-9M13.73 21a2 2 0 0 1-3.46 0");
        static final Shape MINIMIZE = Svg.path("M4 12H20");
        static final Shape CLOSE = Svg.path("M5 5L19 19M19 5L5 19");
        static final Shape HOME = Svg.path("M3 9l9-7 9 7M9 22V12h6v10M3 9v11a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V9");
        static final Shape NEWS = Svg.path("M4 11a9 9 0 0 1 9 9M4 4a16 16 0 0 1 16 16");
        static final Shape NEWS_DOT = new Ellipse2D.Double(3.6, 17.6, 2.8, 2.8);
        static final Shape SHOP = Svg
            .path("M6 2 3 6v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6l-3-4ZM3 6H21M16 10a4 4 0 0 1-8 0");
        static final Shape CHAT = Svg.path(
            "M21 11.5a8.38 8.38 0 0 1-4.5 7.4 8.5 8.5 0 0 1-9.3-1.1L3 21l1.9-5.7a8.38 8.38 0 0 1 2.4-10.9A8.5 8.5 0 0 1"
                + " 21 11Z");
        static final Shape GEAR = Svg.path(
            "M15 12a3 3 0 1 1-6 0a3 3 0 1 1 6 0Z"
                + "M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65"
                + " 1.65 0 0 0-1 1.51V21a2 2 0 0 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2"
                + " 0 1 1-2.83-2.83l.06-.06A1.65 1.65 0 0 0 4.68 15a1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1 0-4h.09A1.65"
                + " 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06A1.65 1.65 0 0 0 9"
                + " 4.68a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0"
                + " 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06A1.65 1.65 0 0 0 19.32 9a1.65 1.65 0 0 0 1.51 1H21a2 2"
                + " 0 0 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1Z");
        static final Shape DOWNLOAD = Svg.path("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3");
        static final Shape PLAY = Svg.path("M6 3.5 19.5 12 6 20.5Z");

        // For the sign-in card (its mockup's own inline SVGs).
        static final Shape FLAME_HEART =
            Svg.path("M12 9.5c1.9 1.7 2.9 3.3 2.9 5 0 1.7-1.3 3-2.9 3s-2.9-1.3-2.9-3c0-1.7 1-3.3 2.9-5z");
        static final Shape SHIELD_CHECK = Svg.path(
            "M12 2.5 4.5 5.5v6c0 4.6 3.1 8.3 7.5 10 4.4-1.7 7.5-5.4 7.5-10v-6zM8.8 12.2l2.3 2.3 4.2-4.5");
        static final Shape ALERT_CIRCLE =
            Svg.path("M21.5 12a9.5 9.5 0 1 1-19 0a9.5 9.5 0 1 1 19 0ZM12 7.5V13M12 16.5h.01");
        static final Shape EYE = Svg.path(
            "M1.5 12S5.5 4.5 12 4.5 22.5 12 22.5 12 18.5 19.5 12 19.5 1.5 12 1.5 12ZM15 12a3 3 0 1 1-6 0a3 3 0 1 1"
                + " 6 0Z");
        static final Shape ARROW_LOGIN = Svg.path("M5 12h14M13 6l6 6-6 6");
        // Chrome's own check mark, as it draws it in a 16px box.
        static final Shape TICK = Svg.path("M11.65 1.95 13.7 3.45 6.45 12.35 2.45 8.05 4 6.45 6.15 8.6Z");

        // For the pages - same Feather set (their lines, circles and polylines written out as paths).
        static final Shape ARROW_RIGHT = Svg.path("M5 12H19M12 5l7 7-7 7");
        static final Shape EXTERNAL =
            Svg.path("M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6M15 3h6v6M10 14 21 3");
        static final Shape REFRESH = Svg
            .path("M23 4V10H17M1 20V14H7M3.51 9a9 9 0 0 1 14.85-3.36L23 10M1 14l4.64 4.36A9 9 0 0 0 20.49 15");
        static final Shape ALERT = Svg.path(
            "M10.29 3.86 1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0zM12 9V13"
                + "M12 17H12.01");
        static final Shape AWARD =
            Svg.path("M19 8a7 7 0 1 1-14 0a7 7 0 1 1 14 0ZM8.21 13.89 7 23 12 20 17 23 15.79 13.88");
        static final Shape KEY = Svg.path(
            "M21 2l-2 2m-7.61 7.61a5.5 5.5 0 1 1-7.778 7.778 5.5 5.5 0 0 1 7.777-7.777zm0 0L15.5 7.5m0 0l3 3L22"
                + " 7l-3-3m-3.5 3.5L19 4");
        static final Shape GIFT = Svg.path(
            "M20 12V22H4V12M2 7H22V12H2ZM12 22V7M12 7H7.5a2.5 2.5 0 0 1 0-5C11 2 12 7 12 7zM12 7h4.5a2.5 2.5 0 0 0"
                + " 0-5C13 2 12 7 12 7z");
        static final Shape STAR = Svg.path(
            "M12 2 15.09 8.26 22 9.27 17 14.14 18.18 21.02 12 17.77 5.82 21.02 7 14.14 2 9.27 8.91 8.26Z");
        static final Shape ZAP = Svg.path("M13 2 3 14H12L11 22 21 10H12Z");
        static final Shape PACKAGE = Svg.path(
            "M16.5 9.4 7.5 4.21M21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1"
                + " 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16zM3.27 6.96 12 12.01 20.73 6.96M12 22.08V12");
        static final Shape SHIELD = Svg.path("M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z");
        static final Shape HEART = Svg.path(
            "M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12"
                + " 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z");
        static final Shape USERS = Svg.path(
            "M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2M13 7a4 4 0 1 1-8 0a4 4 0 1 1 8 0ZM23 21v-2a4 4 0 0"
                + " 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75");
        static final Shape FLAG = Svg.path("M4 15s1-1 4-1 5 2 8 2 4-1 4-1V3s-1 1-4 1-5-2-8-2-4 1-4 1zM4 22V15");
        static final Shape CALENDAR =
            Svg.path("M5 4H19a2 2 0 0 1 2 2V20a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2ZM16 2V6M8 2V6M3 10H21");

        private Icons() {}

        /** The icons pages.json can ask for by name ({@code "icon": "key"}) - Feather's own names. */
        static Shape named(String name, Shape otherwise) {
            switch (name == null ? "" : name.toLowerCase(java.util.Locale.ROOT)) {
                case "award":
                    return AWARD;
                case "key":
                    return KEY;
                case "gift":
                    return GIFT;
                case "star":
                    return STAR;
                case "zap":
                    return ZAP;
                case "package":
                    return PACKAGE;
                case "shield":
                    return SHIELD;
                case "heart":
                    return HEART;
                case "users":
                    return USERS;
                case "flag":
                    return FLAG;
                case "calendar":
                    return CALENDAR;
                case "bell":
                    return BELL;
                case "chat":
                    return CHAT;
                case "bag":
                    return SHOP;
                case "home":
                    return HOME;
                default:
                    return otherwise;
            }
        }

        static Shape of(NavGlyph glyph) {
            switch (glyph) {
                case HOME:
                    return HOME;
                case NEWS:
                    return NEWS;
                case SHOP:
                    return SHOP;
                case CHAT:
                    return CHAT;
                default:
                    return GEAR;
            }
        }
    }

    /** Just enough of the SVG path grammar for {@link Icons}: M L H V C S A Z, absolute and relative,
     *  with the compact number forms icon sets use ("-.2", "1.4.6", arc flags glued to what follows). */
    private static final class Svg {

        private final String data;
        private int at;

        private Svg(String data) {
            this.data = data;
        }

        static Path2D.Double path(String data) {
            return new Svg(data).parse();
        }

        private Path2D.Double parse() {
            Path2D.Double path = new Path2D.Double();
            double x = 0;
            double y = 0;
            double startX = 0;
            double startY = 0;
            double controlX = 0;
            double controlY = 0;
            char command = 'M';
            char previous = ' ';
            while (true) {
                skipSeparators();
                if (at >= data.length()) {
                    return path;
                }
                if (Character.isLetter(data.charAt(at))) {
                    command = data.charAt(at++);
                } else if (command == 'M') {
                    command = 'L'; // further coordinate pairs after a moveTo are implicit lineTo's
                } else if (command == 'm') {
                    command = 'l';
                }
                boolean relative = Character.isLowerCase(command);
                double ox = relative ? x : 0;
                double oy = relative ? y : 0;
                char kind = Character.toUpperCase(command);
                switch (kind) {
                    case 'M':
                        x = ox + number();
                        y = oy + number();
                        path.moveTo(x, y);
                        startX = x;
                        startY = y;
                        break;
                    case 'L':
                        x = ox + number();
                        y = oy + number();
                        path.lineTo(x, y);
                        break;
                    case 'H':
                        x = ox + number();
                        path.lineTo(x, y);
                        break;
                    case 'V':
                        y = oy + number();
                        path.lineTo(x, y);
                        break;
                    case 'C':
                    case 'S': {
                        double x1;
                        double y1;
                        if (kind == 'C') {
                            x1 = ox + number();
                            y1 = oy + number();
                        } else {
                            // smooth curveTo: first control point mirrors the previous curve's second one
                            boolean afterCurve = previous == 'C' || previous == 'S';
                            x1 = afterCurve ? 2 * x - controlX : x;
                            y1 = afterCurve ? 2 * y - controlY : y;
                        }
                        controlX = ox + number();
                        controlY = oy + number();
                        x = ox + number();
                        y = oy + number();
                        path.curveTo(x1, y1, controlX, controlY, x, y);
                        break;
                    }
                    case 'A': {
                        double rx = number();
                        double ry = number();
                        double rotation = number();
                        boolean largeArc = flag();
                        boolean sweep = flag();
                        double ex = ox + number();
                        double ey = oy + number();
                        arc(path, x, y, rx, ry, rotation, largeArc, sweep, ex, ey);
                        x = ex;
                        y = ey;
                        break;
                    }
                    case 'Z':
                        path.closePath();
                        x = startX;
                        y = startY;
                        break;
                    default:
                        throw new IllegalArgumentException("Unsupported SVG path command: " + command);
                }
                previous = kind;
            }
        }

        private void skipSeparators() {
            while (at < data.length() && (data.charAt(at) == ' ' || data.charAt(at) == ',')) {
                at++;
            }
        }

        private double number() {
            skipSeparators();
            int start = at;
            if (at < data.length() && (data.charAt(at) == '-' || data.charAt(at) == '+')) {
                at++;
            }
            boolean seenDot = false;
            while (at < data.length()) {
                char c = data.charAt(at);
                if (c == '.' && !seenDot) {
                    seenDot = true;
                } else if (c < '0' || c > '9') {
                    break;
                }
                at++;
            }
            return Double.parseDouble(data.substring(start, at));
        }

        private boolean flag() {
            skipSeparators();
            return data.charAt(at++) == '1';
        }

        /** SVG elliptical arc (endpoint form) as cubic Béziers - the conversion from the SVG spec's
         *  implementation notes (F.6.5), one curve per quarter turn at most. */
        private static void arc(Path2D.Double path, double x0, double y0, double rx, double ry, double rotation,
            boolean largeArc, boolean sweep, double x, double y) {
            if (rx == 0 || ry == 0 || (x0 == x && y0 == y)) {
                path.lineTo(x, y);
                return;
            }
            rx = Math.abs(rx);
            ry = Math.abs(ry);
            double phi = Math.toRadians(rotation);
            double cos = Math.cos(phi);
            double sin = Math.sin(phi);
            double hx = (x0 - x) / 2;
            double hy = (y0 - y) / 2;
            double px = cos * hx + sin * hy;
            double py = -sin * hx + cos * hy;
            double lambda = px * px / (rx * rx) + py * py / (ry * ry);
            if (lambda > 1) {
                rx *= Math.sqrt(lambda);
                ry *= Math.sqrt(lambda);
            }
            double numerator = rx * rx * ry * ry - rx * rx * py * py - ry * ry * px * px;
            double denominator = rx * rx * py * py + ry * ry * px * px;
            double factor = Math.sqrt(Math.max(0, numerator / denominator)) * (largeArc == sweep ? -1 : 1);
            double cxp = factor * rx * py / ry;
            double cyp = -factor * ry * px / rx;
            double cx = cos * cxp - sin * cyp + (x0 + x) / 2;
            double cy = sin * cxp + cos * cyp + (y0 + y) / 2;
            double theta = Math.atan2((py - cyp) / ry, (px - cxp) / rx);
            double delta = Math.atan2((-py - cyp) / ry, (-px - cxp) / rx) - theta;
            if (sweep && delta < 0) {
                delta += 2 * Math.PI;
            } else if (!sweep && delta > 0) {
                delta -= 2 * Math.PI;
            }
            int segments = (int) Math.ceil(Math.abs(delta) / (Math.PI / 2) - 1e-9);
            double step = delta / segments;
            double handle = 4.0 / 3.0 * Math.tan(step / 4);
            for (int i = 0; i < segments; i++) {
                double a1 = theta + i * step;
                double a2 = a1 + step;
                double[] c1 = {Math.cos(a1) - handle * Math.sin(a1), Math.sin(a1) + handle * Math.cos(a1)};
                double[] c2 = {Math.cos(a2) + handle * Math.sin(a2), Math.sin(a2) - handle * Math.cos(a2)};
                double[] end = {Math.cos(a2), Math.sin(a2)};
                path.curveTo(
                    cx + cos * rx * c1[0] - sin * ry * c1[1],
                    cy + sin * rx * c1[0] + cos * ry * c1[1],
                    cx + cos * rx * c2[0] - sin * ry * c2[1],
                    cy + sin * rx * c2[0] + cos * ry * c2[1],
                    cx + cos * rx * end[0] - sin * ry * end[1],
                    cy + sin * rx * end[0] + cos * ry * end[1]);
            }
        }
    }

    /** The handful of image operations CSS gives the mockup for free and Java2D doesn't: gaussian blur
     *  (backdrop-filter, box-shadow, drop-shadow) and a decent downscale. */
    private static final class Fx {

        private Fx() {}

        /** Standard normal cumulative distribution (Abramowitz &amp; Stegun 7.1.26, accurate to ~1e-7). */
        static double normalCdf(double z) {
            double x = Math.abs(z) / Math.sqrt(2);
            double t = 1 / (1 + 0.3275911 * x);
            double poly = ((((1.061405429 * t - 1.453152027) * t + 1.421413741) * t - 0.284496736) * t + 0.254829592)
                * t;
            double erf = 1 - poly * Math.exp(-x * x);
            return z >= 0 ? 0.5 * (1 + erf) : 0.5 * (1 - erf);
        }

        /** How much of the segment [from, to] a gaussian centered on {@code x} covers (0..1) - i.e. the
         *  profile of a blurred rectangle along one axis, which is all the box-shadow of a rectangle is. */
        static double coverage(double x, double from, double to, double sigma) {
            return normalCdf((x - from) / sigma) - normalCdf((x - to) / sigma);
        }

        /** Gaussian blur of one w*h plane, in place, transparent/zero beyond the edges. Large radii use
         *  the three-box-blur approximation browsers use too (cost independent of the radius). */
        static void blur(float[] plane, int w, int h, double sigma) {
            if (sigma < 0.1 || w <= 0 || h <= 0) {
                return;
            }
            float[] line = new float[Math.max(w, h)];
            if (sigma < 2) {
                int radius = (int) Math.ceil(sigma * 3);
                float[] kernel = new float[2 * radius + 1];
                float total = 0;
                for (int i = -radius; i <= radius; i++) {
                    kernel[i + radius] = (float) Math.exp(-(i * i) / (2 * sigma * sigma));
                    total += kernel[i + radius];
                }
                for (int i = 0; i < kernel.length; i++) {
                    kernel[i] /= total;
                }
                for (int y = 0; y < h; y++) {
                    convolveLine(plane, y * w, 1, w, kernel, line);
                }
                for (int x = 0; x < w; x++) {
                    convolveLine(plane, x, w, h, kernel, line);
                }
                return;
            }
            int d = (int) Math.floor(sigma * 3 * Math.sqrt(2 * Math.PI) / 4 + 0.5);
            int[][] passes = d % 2 == 1 ? new int[][] {{d / 2, d / 2}, {d / 2, d / 2}, {d / 2, d / 2}}
                : new int[][] {{d / 2, d / 2 - 1}, {d / 2 - 1, d / 2}, {d / 2, d / 2}};
            for (int[] pass : passes) {
                for (int y = 0; y < h; y++) {
                    boxLine(plane, y * w, 1, w, pass[0], pass[1], line);
                }
                for (int x = 0; x < w; x++) {
                    boxLine(plane, x, w, h, pass[0], pass[1], line);
                }
            }
        }

        private static void convolveLine(float[] plane, int offset, int stride, int n, float[] kernel, float[] line) {
            int radius = kernel.length / 2;
            for (int i = 0; i < n; i++) {
                float sum = 0;
                for (int j = Math.max(0, i - radius); j <= Math.min(n - 1, i + radius); j++) {
                    sum += plane[offset + j * stride] * kernel[j - i + radius];
                }
                line[i] = sum;
            }
            for (int i = 0; i < n; i++) {
                plane[offset + i * stride] = line[i];
            }
        }

        /** Running mean over [i - left, i + right] along one row or column. */
        private static void boxLine(float[] plane, int offset, int stride, int n, int left, int right, float[] line) {
            float norm = 1F / (left + right + 1);
            float sum = 0;
            for (int i = 0; i <= right && i < n; i++) {
                sum += plane[offset + i * stride];
            }
            for (int i = 0; i < n; i++) {
                line[i] = sum * norm;
                int entering = i + 1 + right;
                if (entering < n) {
                    sum += plane[offset + entering * stride];
                }
                int leaving = i - left;
                if (leaving >= 0) {
                    sum -= plane[offset + leaving * stride];
                }
            }
            for (int i = 0; i < n; i++) {
                plane[offset + i * stride] = line[i];
            }
        }

        /** {@code source} halved as many times as it can be without going under w x h. A single bilinear
         *  drawImage from a much bigger picture only ever looks at 4 source pixels per output pixel and
         *  comes out jagged (the 900px logo shown ~370px wide is the case that matters) - halving first
         *  leaves less than a 2x reduction for that last step. */
        static BufferedImage halveToward(Image source, double w, double h) {
            int sw = source.getWidth(null);
            int sh = source.getHeight(null);
            BufferedImage current = step(source, sw, sh);
            while (sw / 2 >= w && sh / 2 >= h) {
                sw /= 2;
                sh /= 2;
                current = step(current, sw, sh);
            }
            return current;
        }

        /** {@code source} resampled to exactly w x h. */
        static BufferedImage resize(Image source, int w, int h) {
            BufferedImage current = halveToward(source, w, h);
            return current.getWidth() == w && current.getHeight() == h ? current : step(current, w, h);
        }

        private static BufferedImage step(Image source, int w, int h) {
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(source, 0, 0, w, h, null);
            g.dispose();
            return out;
        }

        /** The pixels of a TYPE_INT_* image, live: reads and writes go straight to the image, which is
         *  many times faster than getRGB/setRGB over a whole picture. Only for scratch images - Java2D
         *  stops accelerating an image whose buffer has been handed out. */
        static int[] pixels(BufferedImage image) {
            return ((DataBufferInt) image.getRaster()
                .getDataBuffer()).getData();
        }
    }

    /** A pre-rendered picture at the screen's real pixel density, and where its top-left corner goes
     *  (in device pixels from the card's own top-left corner). */
    private static final class Sprite {

        final BufferedImage image;
        final int x;
        final int y;

        Sprite(BufferedImage image, int x, int y) {
            this.image = image;
            this.x = x;
            this.y = y;
        }
    }

    /** The shape of a frosted panel as coverage (0..255 per device pixel, row by row) - what an ember
     *  passing behind the panel is cut out with. (x, y): its top-left corner, in device pixels from the
     *  card's. */
    private static final class Mask {

        final int x;
        final int y;
        final int w;
        final int h;
        final byte[] coverage;

        Mask(int x, int y, int w, int h, byte[] coverage) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.coverage = coverage;
        }
    }

    /** The cards of a page, as the pictures of their glass and as masks. */
    private static final class Panels {

        final List<Sprite> glass = new ArrayList<>();
        final List<Mask> masks = new ArrayList<>();
    }

    /** The whole main screen. Children are only the things the player interacts with (pseudo field,
     *  Jouer, nav/window icons, link pills, a page's clickable spots); everything else is painted here,
     *  back to front in the same stacking order as the mockup's markup:
     *
     *  <pre>
     *  .bg (image + dark veil + ember glow) -> .vignette -> .embers -> logo with its drop shadows
     *    -> frosted-glass panels (sidebar, profile pill, link pills) -> glows -> text and icons
     *  </pre>
     *
     *  <p>
     *  Anything that needs a blur (the veil's vignette, backdrop-filter, box-shadow, drop-shadow) is
     *  rendered once into a {@link Sprite} at the screen's pixel density and then just blitted, and the
     *  animation only ever repaints the few pixels around each ember (see {@link #tick}), so the drifting
     *  embers cost next to nothing.
     *
     *  <p>
     *  The nav rail swaps the home column (logo, link pills, tagline) for one of three pages - see
     *  {@link View} and the "pages" section at the end of this class. Everything else stays put: top
     *  bar, rail, and the status row + Jouer, so the game can be started from any of them. */
    private final class MainCard extends JPanel {

        // -Dfurymc.noMotion=true freezes the embers and the Jouer sheen (static picture, no timer).
        private final boolean motion = !Boolean.getBoolean("furymc.noMotion");

        // Swing px per mockup px (see doLayout).
        private double s = MAIN_WIDTH / Mock.W;

        // The mockup's font sizes, in its CSS px.
        private final Font brandFont = Fonts.CINZEL_800.deriveFont(12.5F);
        private final Font avatarFont = Fonts.CINZEL_800.deriveFont(11F);
        private final Font nameFont = Fonts.RAJDHANI_600.deriveFont(13.5F);
        private final Font linkFont = Fonts.RAJDHANI_600.deriveFont(13.5F);
        private final Font taglineFont = Fonts.RAJDHANI_500.deriveFont(14.5F);
        private final Font taglineLeadFont = Fonts.RAJDHANI_600.deriveFont(14.5F);
        private final Font statusFont = Fonts.RAJDHANI_600.deriveFont(12F);
        private final Font statusStrongFont = Fonts.RAJDHANI_700.deriveFont(12F);
        private final Font statusSepFont = Fonts.RAJDHANI_500.deriveFont(11F);
        private final Font versionFont = Fonts.RAJDHANI_500.deriveFont(11F);
        private final Font versionStrongFont = Fonts.RAJDHANI_600.deriveFont(11F);

        // Cinzel's pair kerning for the two brand words, in em (F-U 0, U-R -15, R-Y -42; M-C -7).
        private final double[] kerningFury = {0, -0.015, -0.042};
        private final double[] kerningMc = {-0.007};

        private final NavIconButton[] nav = new NavIconButton[5];
        private final LinkPill[] links = new LinkPill[3];
        private final HoverLogo logoHotspot = new HoverLogo();
        private final BellIcon bell = new BellIcon();
        private final WindowControlButton minimizeButton = new WindowControlButton(false);
        private final WindowControlButton closeButton = new WindowControlButton(true);
        private final EditPseudoIcon editIcon = new EditPseudoIcon();

        // Results of doLayout, in mockup px.
        private double pillX = 560.688;
        private double pillW = 117.594;
        private double logoTop = 180.234;
        private double logoH = 253.859;
        private double linksTop = 442.094;
        private double taglineTop = 496.094;
        private final Rectangle2D.Double[] linkBoxes =
            {new Rectangle2D.Double(), new Rectangle2D.Double(), new Rectangle2D.Double()};
        private List<List<Run>> taglineLines;

        // Pre-rendered layers (see ensureLayers).
        private Image backgroundSource;
        private Image logoSource;
        private double layersDensity;
        private String layersLayout;
        private Sprite backdrop;
        private Sprite logo;
        private Sprite sidebarGlass;
        private Sprite pillGlass;
        private String pillGlassLayout;
        private final Sprite[] linkGlass = new Sprite[3];
        private Sprite navGlow;
        private Sprite playGlow;
        private Sprite bellGlow;
        private final Sprite[] dotGlow = new Sprite[3];
        private BufferedImage ember;
        // The same dot as seen through frosted glass (blurred) - as a sprite, and as the coverage that
        // sprite was made from (emberSoftSize² values), for when a panel's edge cuts through it.
        private BufferedImage emberSoftSprite;
        private float[] emberSoft;
        private int emberSoftSize;

        // The frosted panels, for the embers that drift behind them: {shape, the same as an antialiased
        // mask, how much of an ember still shows through the panel's tint}.
        private Shape[] glassShapes = new Shape[0];
        private Mask[] glassMasks = new Mask[0];
        private float[] glassTransmission = new float[0];
        private Mask sidebarMask;
        private Mask pillMask;
        private final Mask[] linkMasks = new Mask[3];
        private BufferedImage emberScratch;
        private int[] emberScratchPixels;

        // The text, icons and hairlines the card draws itself, each kept as a pre-rendered picture.
        private final Zone topBarZone = new Zone(this::paintTopBar);
        private final Zone sidebarZone = new Zone(this::paintSidebar);
        private final Zone taglineZone = new Zone(this::paintTagline);
        private final Zone bottomBarZone = new Zone(this::paintBottomBar);
        private final Zone[] zones = {topBarZone, sidebarZone, taglineZone, bottomBarZone};

        private final Timer clock = new Timer(33, e -> tick());
        private long startNanos = System.nanoTime();
        // The moment (seconds since start) the animation is drawn at - advanced by tick() only, so that a
        // repaint for any other reason finds the embers exactly where the last frame left them.
        private double frameTime;
        // Where each ember was painted last (Swing px), i.e. what to repaint to erase it.
        private final Rectangle[] emberDirty = new Rectangle[26];
        // .ember-dot: {left (0..1), animation-delay (s), animation-duration (s), --drift (px)}
        private final double[][] embers = new double[26][];
        private float logoZoom = 1F;

        // Which screen the column right of the rail shows, and - when that's a page - the page as laid
        // out by contentChanged(): its frosted cards (mockup px), what gets painted on them, and the
        // spots that answer the mouse.
        private View view = View.HOME;
        private float viewFade = 1F; // 0 -> 1 while the screen just switched to fades in
        private double navMarker; // the slot the rail's "you are here" marker is at; it slides
        private final Timer viewClock = new Timer(15, e -> viewTick());
        private final Zone pageZone = new Zone(this::paintPage);
        private final List<RoundRectangle2D.Double> pageCards = new ArrayList<>();
        private final List<java.util.function.Consumer<Graphics2D>> pageInk = new ArrayList<>();
        private final List<PageSpot> spots = new ArrayList<>();
        private final List<Sprite> pageGlass = new ArrayList<>();
        private String pageCardsKey = "";
        private String glassLayout;
        private Shape pillShape;
        // Going back to a page already seen shouldn't cost anything: its cards' glass and its painted
        // content are kept - the first by the cards' geometry, the second until contentChanged().
        private BufferedImage frost;
        private final Map<String, Panels> pageGlassKept = new HashMap<>();
        private final Sprite[] pageInkKept = new Sprite[View.values().length];
        private final Sprite[] linkGlow = new Sprite[3];

        // The pages' type scale (mockup px), built on the main screen's two families.
        private final Font overlineFont = Fonts.RAJDHANI_600.deriveFont(11.5F);
        private final Font pageTitleFont = Fonts.CINZEL_800.deriveFont(26F);
        private final Font chipFont = Fonts.RAJDHANI_700.deriveFont(11F);
        private final Font dateFont = Fonts.RAJDHANI_500.deriveFont(12.5F);
        private final Font headlineFont = Fonts.RAJDHANI_700.deriveFont(24F);
        private final Font bodyFont = Fonts.RAJDHANI_500.deriveFont(14.5F);
        private final Font cardTitleFont = Fonts.RAJDHANI_700.deriveFont(17F);
        private final Font cardTextFont = Fonts.RAJDHANI_500.deriveFont(13.5F);
        private final Font shopNameFont = Fonts.RAJDHANI_700.deriveFont(19F);
        private final Font priceFont = Fonts.RAJDHANI_700.deriveFont(20F);
        private final Font moreFont = Fonts.RAJDHANI_600.deriveFont(13.5F);
        private final Font buttonFont = Fonts.RAJDHANI_700.deriveFont(15.5F);

        MainCard() {
            setLayout(null);
            setOpaque(true);
            setBackground(Color.BLACK);

            // The pseudo inside the profile pill: the signed-in account's, there to be read. (It was a
            // text field to type an offline-mode pseudo in; still a JTextField, never editable, so the
            // pill keeps sizing itself around it as before.)
            pseudoField = new PseudoField("");
            pseudoField.setOpaque(false);
            pseudoField.setBorder(null);
            pseudoField.setEditable(false);
            pseudoField.setFocusable(false);
            pseudoField.setForeground(INK);
            pseudoField.setFont(Fonts.RAJDHANI_600.deriveFont((float) (13.5 * s)));
            add(pseudoField);

            // The mockup's "logout" glyph, now doing what it shows.
            editIcon.setToolTipText("Se déconnecter");
            editIcon.addMouseListener(new MouseAdapter() {

                @Override
                public void mouseClicked(MouseEvent e) {
                    signOut();
                }
            });
            add(editIcon);

            // Decorative only (no real notification feed exists to report on), kept since the reference
            // DA places one here.
            bell.setToolTipText("Aucune notification");
            add(bell);
            minimizeButton.addActionListener(e -> FuryMcLauncher.this.setState(JFrame.ICONIFIED));
            add(minimizeButton);
            closeButton.addActionListener(
                e -> FuryMcLauncher.this
                    .dispatchEvent(new WindowEvent(FuryMcLauncher.this, WindowEvent.WINDOW_CLOSING)));
            add(closeButton);

            // Accueil/Actualités/Boutique/Discord each show their screen (see View, declared in the same
            // order), then Paramètres at the bottom opens its dialog as before.
            String[] tooltips = {"Accueil / Jouer", "Actualités", "Boutique", "Communauté Discord", "Paramètres"};
            for (NavGlyph glyph : NavGlyph.values()) {
                int slot = glyph.ordinal();
                nav[slot] = new NavIconButton(glyph, slot, tooltips[slot]);
                if (glyph == NavGlyph.GEAR) {
                    nav[slot].addActionListener(e -> openSettings());
                } else {
                    nav[slot].addActionListener(e -> show(View.values()[slot]));
                }
                add(nav[slot]);
            }

            // Discord/Site Web/Boutique: where they lead comes from pages.json (see followLink) - still
            // no address guessed or hardcoded here.
            links[0] = new LinkPill("Discord", false, 0);
            links[1] = new LinkPill("Site Web", false, 1);
            links[2] = new LinkPill("Boutique", true, 2);
            for (LinkPill link : links) {
                add(link);
            }

            add(logoHotspot);

            playButton = new PlayButton();
            playButton.addActionListener(e -> onPlay());
            add(playButton);

            // Generous rectangles: they have to hold the glows too (bell dot, nav bar, Jouer's shadow).
            topBarZone.bounds(0, 0, Mock.W, 76);
            sidebarZone.bounds(
                0,
                Mock.NAV_Y[0] - 20,
                Mock.NAV_X + Mock.NAV + 4,
                Mock.NAV_Y[View.values().length - 1] - Mock.NAV_Y[0] + Mock.NAV + 40);
            pageZone.bounds(Page.X - 4, 84, Page.W + 8, Page.BOTTOM + 4 - 84);
            bottomBarZone.bounds(60, Mock.STATUS_DOT_Y - 20, Mock.BAR_RIGHT - 56, Mock.H - Mock.STATUS_DOT_Y + 20);

            Random random = new Random();
            for (int i = 0; i < embers.length; i++) {
                // Same ranges as the mockup's script: left 0-100%, delay 0-10s, duration 7-13s, drift +-30px.
                embers[i] = new double[] {random.nextDouble(), random.nextDouble() * 10, 7 + random.nextDouble() * 6,
                    Math.round(random.nextDouble() * 60 - 30)};
            }
        }

        /** Loads the artwork and pre-renders every layer for the size this card is about to be shown at.
         *  Takes a few hundred ms, so it's called behind the loading card's last status line (see
         *  beginTransitionToMain) rather than left to the first paint - that would be in the middle of
         *  the fade, with no window on screen. */
        void prepare() {
            try {
                loadArtwork();
            } catch (LauncherException e) {
                // A missing image: start() is about to run into it again and that's where it gets
                // reported - once.
                return;
            }
            layoutFor(MAIN_SIZE.width);
            ensureLayers(screenScale() * s);
        }

        /** How many device pixels Windows gives one Swing pixel on this screen (1.25 at "125%", ...). */
        private double screenScale() {
            GraphicsConfiguration gc = getGraphicsConfiguration();
            return gc == null ? 1 : gc.getDefaultTransform()
                .getScaleX();
        }

        /** Called when this card becomes the visible one (see transitionToMain, which runs while the
         *  window is still faded out): makes sure the layers are there (a no-op after prepare()), hands
         *  the keyboard to Jouer and starts the embers. */
        void start() {
            loadArtwork();
            FuryMcLauncher.this.validate();
            ensureLayers(screenScale() * s);
            startNanos = System.nanoTime();
            // Jouer gets the keyboard: the screen comes up without a caret anywhere (as in the mockup),
            // and Espace starts the game. With nobody signed in, the sign-in card takes it right after
            // (see transitionToMain).
            playButton.requestFocusInWindow();
            if (motion) {
                clock.start();
                // No point repainting 30 times a second into a minimized window.
                FuryMcLauncher.this.addWindowListener(new WindowAdapter() {

                    @Override
                    public void windowIconified(WindowEvent e) {
                        clock.stop();
                    }

                    @Override
                    public void windowDeiconified(WindowEvent e) {
                        clock.start();
                    }
                });
            }
        }

        private void loadArtwork() {
            if (backgroundSource == null) {
                backgroundSource = loadImage("/background.png");
                logoSource = loadImage("/logo.png");
            }
        }

        /** To call when someone signs in or out: the profile pill shows that account's pseudo, or isn't
         *  there at all while nobody is signed in (the sign-in card's mockup has no pill). */
        void sessionChanged() {
            SiteAuth.Session account = session;
            pseudoField.setText(account == null ? "" : account.username);
            pseudoField.setVisible(account != null);
            editIcon.setVisible(account != null);
            revalidate();
            doLayout();
            refresh();
        }

        /** To call after changing anything the card itself draws (status row, version, pseudo, bell
         *  hover...): its text and icons are kept as pre-rendered {@link Zone}s, a plain repaint() would
         *  just show the old ones again. */
        void refresh() {
            for (Zone zone : zones) {
                zone.sprite = null;
            }
            repaint();
        }

        // ---- layout -------------------------------------------------------------------------------

        /** Places a child on the mockup rectangle (x, y, w, h), grown by {@code slack} mockup px on every
         *  side (a bigger click target than the 16px glyph the mockup draws, for the icons). */
        private void place(JComponent child, double x, double y, double w, double h, double slack) {
            int left = (int) Math.floor((x - slack) * s);
            int top = (int) Math.floor((y - slack) * s);
            int right = (int) Math.ceil((x + w + slack) * s);
            int bottom = (int) Math.ceil((y + h + slack) * s);
            child.setBounds(left, top, right - left, bottom - top);
        }

        @Override
        public void doLayout() {
            if (getWidth() > 0) {
                layoutFor(getWidth());
            }
        }

        /** The mockup's layout, redone by hand for a card {@code width} Swing px wide: its boxes are
         *  either at fixed places or follow from the width of a piece of text, so there's nothing a
         *  layout manager would add here. */
        private void layoutFor(int width) {
            s = width / Mock.W;

            // .topbar { justify-content: space-between }: brand | profile pill | window controls - the
            // pill is as wide as its content, and sits where the leftover space is split evenly.
            Font fieldFont = Fonts.RAJDHANI_600.deriveFont((float) (13.5 * s));
            if (!fieldFont.equals(pseudoField.getFont())) {
                pseudoField.setFont(fieldFont);
            }
            FontMetrics fieldMetrics = pseudoField.getFontMetrics(fieldFont);
            // The name is as wide as the mockup's label, except while it's being typed: the text field
            // lays its glyphs out on whole pixels (a little wider) and needs room for the caret.
            double nameWidth = pseudoField.isFocusOwner()
                ? Math.min((fieldMetrics.stringWidth(pseudoField.getText()) + 2) / s, Mock.NAME_MAX)
                : pseudoLabel().width;
            nameWidth = Math.max(nameWidth, 24);
            double wordsWidth =
                Math.max(label("FURY", brandFont, 1, kerningFury).width, label("MC", brandFont, 1, kerningMc).width);
            double brandWidth = Mock.BRAND_MARK + Mock.BRAND_GAP + wordsWidth;
            // .profile-pill { padding: 6px 14px 6px 6px; gap: 9px; border: 1px }: border + padding + avatar
            // 26 + gap + name + gap + logout icon (2px margin + 13) + padding + border
            pillW = 1 + 6 + 26 + 9 + nameWidth + 9 + 2 + 13 + 14 + 1;
            double leftover = Mock.IN_W - 2 * 20 - brandWidth - pillW - Mock.WINCTL_W;
            pillX = Mock.BRAND_X + brandWidth + leftover / 2;

            int nameBaseline = (int) Math.round((Mock.PILL_Y + Mock.NAME_BASELINE) * s);
            pseudoField.setBounds(
                (int) Math.floor((pillX + Mock.NAME_X) * s),
                nameBaseline - fieldMetrics.getAscent(),
                (int) Math.ceil(nameWidth * s) + 1,
                fieldMetrics.getHeight());
            place(editIcon, pillX + pillW - 28, Mock.PILL_Y + 13.5, 13, 13, 5);
            place(bell, Mock.BELL_X, Mock.ICON_Y, Mock.ICON, Mock.ICON, 5);
            place(minimizeButton, Mock.MINIMIZE_X, Mock.ICON_Y, Mock.ICON, Mock.ICON, 7);
            place(closeButton, Mock.CLOSE_X, Mock.ICON_Y, Mock.ICON, Mock.ICON, 7);

            for (int i = 0; i < nav.length; i++) {
                place(nav[i], Mock.NAV_X, Mock.NAV_Y[i], Mock.NAV, Mock.NAV, 0);
            }

            // .content { justify-content: center; align-items: center }: logo, link pills, tagline
            if (taglineLines == null) {
                taglineLines = wrapTagline();
            }
            if (logoSource != null) {
                logoH = Mock.LOGO_W * logoSource.getHeight(null) / logoSource.getWidth(null);
            }
            double taglineH = taglineLines.size() * Mock.TAGLINE_LINE;
            double columnH = logoH + Mock.LOGO_GAP + Mock.LINK_H + Mock.LINKS_GAP_BELOW + taglineH;
            logoTop = Mock.CONTENT_CY - columnH / 2;
            linksTop = logoTop + logoH + Mock.LOGO_GAP;
            taglineTop = linksTop + Mock.LINK_H + Mock.LINKS_GAP_BELOW;
            taglineZone
                .bounds(Mock.CONTENT_CX - Mock.TAGLINE_W / 2 - 4, taglineTop - 4, Mock.TAGLINE_W + 8, taglineH + 8);
            place(logoHotspot, Mock.CONTENT_CX - Mock.LOGO_W / 2, logoTop, Mock.LOGO_W, logoH, 0);

            double linksWidth = Mock.LINK_GAP * (links.length - 1);
            for (LinkPill link : links) {
                linksWidth += label(link.text, linkFont, 0.27).width + 2 * Mock.LINK_PAD;
            }
            double linkX = Mock.CONTENT_CX - linksWidth / 2;
            for (int i = 0; i < links.length; i++) {
                double linkWidth = label(links[i].text, linkFont, 0.27).width + 2 * Mock.LINK_PAD;
                linkBoxes[i].setRect(linkX, linksTop, linkWidth, Mock.LINK_H);
                place(links[i], linkX, linksTop, linkWidth, Mock.LINK_H, 0);
                linkX += linkWidth + Mock.LINK_GAP;
            }

            place(playButton, Mock.BAR_X, Mock.PLAY_Y, Mock.PLAY_W, Mock.PLAY_H, 0);
            for (PageSpot spot : spots) {
                place(spot, spot.box.x, spot.box.y, spot.box.width, spot.box.height, 0);
            }
        }

        /** Breaks the tagline the way the browser does in the mockup: greedy, at spaces, into
         *  {@link Mock#TAGLINE_W} - the bold lead-in and the rest are measured each in their own weight. */
        private List<List<Run>> wrapTagline() {
            List<String> words = new ArrayList<>();
            List<Boolean> strong = new ArrayList<>();
            for (String word : TAGLINE_LEAD.split(" ")) {
                words.add(word);
                strong.add(Boolean.TRUE);
            }
            for (String word : TAGLINE_REST.split(" ")) {
                words.add(word);
                strong.add(Boolean.FALSE);
            }

            List<List<Run>> lines = new ArrayList<>();
            List<Run> line = new ArrayList<>();
            StringBuilder run = new StringBuilder();
            boolean runStrong = true;
            double lineWidth = 0;
            for (int i = 0; i < words.size(); i++) {
                boolean wordStrong = strong.get(i);
                Font font = wordStrong ? taglineLeadFont : taglineFont;
                double wordWidth = label(words.get(i), font, 0).width;
                double spaceWidth = label(" ", font, 0).width;
                boolean lineEmpty = lineWidth == 0;
                if (!lineEmpty && lineWidth + spaceWidth + wordWidth > Mock.TAGLINE_W) {
                    line.add(taglineRun(run, runStrong));
                    lines.add(line);
                    line = new ArrayList<>();
                    lineWidth = 0;
                    lineEmpty = true;
                } else if (!lineEmpty && wordStrong != runStrong) {
                    line.add(taglineRun(run, runStrong));
                }
                runStrong = wordStrong;
                if (!lineEmpty) {
                    run.append(' ');
                    lineWidth += spaceWidth;
                }
                run.append(words.get(i));
                lineWidth += wordWidth;
            }
            line.add(taglineRun(run, runStrong));
            lines.add(line);
            return lines;
        }

        /** The pseudo as shown while it isn't being edited: .profile-name { font: 600 13.5px Rajdhani;
         *  letter-spacing: .01em }, cut with an ellipsis if someone typed a novel in there. */
        Label pseudoLabel() {
            String pseudo = pseudoField.getText();
            Label label = label(pseudo, nameFont, 0.135);
            while (label.width > Mock.NAME_MAX && pseudo.length() > 1) {
                pseudo = pseudo.substring(0, pseudo.length() - 1);
                label = label(pseudo + "…", nameFont, 0.135);
            }
            return label;
        }

        private Run taglineRun(StringBuilder text, boolean strong) {
            Label label = label(text.toString(), strong ? taglineLeadFont : taglineFont, 0);
            text.setLength(0);
            // .tagline { color: text-muted; font-weight: 500 } b { color: text; font-weight: 600 }
            return new Run(label, strong ? INK : INK_DIM);
        }

        // ---- painting -----------------------------------------------------------------------------

        /** Graphics for one of this card's direct children, set up so the child paints in the same
         *  mockup coordinates as everything else (origin at the card's corner, 1 unit = 1 mockup px)
         *  instead of having to convert to its own little rectangle. */
        Graphics2D mockGraphics(Graphics g, JComponent child) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.translate(-child.getX(), -child.getY());
            hints(g2);
            g2.scale(s, s);
            return g2;
        }

        /** Draws a sprite pixel for pixel. {@code g2} is in mockup coordinates like everywhere else; its
         *  transform is set aside for the blit so the picture isn't resampled. */
        void blit(Graphics2D g2, Sprite sprite, float opacity) {
            if (sprite == null || opacity <= 0) {
                return;
            }
            AffineTransform mock = g2.getTransform();
            Composite composite = g2.getComposite();
            g2.setTransform(new AffineTransform());
            if (opacity < 1) {
                g2.setComposite(AlphaComposite.SrcOver.derive(opacity));
            }
            g2.drawImage(
                sprite.image,
                (int) Math.round(mock.getTranslateX()) + sprite.x,
                (int) Math.round(mock.getTranslateY()) + sprite.y,
                null);
            g2.setComposite(composite);
            g2.setTransform(mock);
        }

        /** One animation frame. Only what actually moves gets repainted: each ember's own little
         *  rectangle (paintImmediately rather than repaint, which would merge them all into one
         *  window-sized dirty region), Jouer for its sheen, and the status dot while it pulses. That
         *  keeps an idle launcher at a few percent of a core even without any graphics acceleration,
         *  instead of redrawing 1100 x 643 pixels thirty times a second. */
        private void tick() {
            if (!isShowing() || ember == null) {
                return;
            }
            frameTime = (System.nanoTime() - startNanos) / 1e9;
            double[] at = new double[3];
            for (int i = 0; i < embers.length; i++) {
                Rectangle before = emberDirty[i];
                Rectangle now = null;
                if (emberAt(i, frameTime, at)) {
                    // An ember behind a frosted panel is drawn from its bigger, blurred sprite.
                    double reach = ember.getWidth() / layersDensity / 2 + 1;
                    double softReach = emberSoftSize / layersDensity / 2 + 1;
                    Rectangle2D.Double soft =
                        new Rectangle2D.Double(at[0] - softReach, at[1] - softReach, 2 * softReach, 2 * softReach);
                    for (Shape glass : glassShapes) {
                        if (glass.intersects(soft)) {
                            reach = softReach;
                        }
                    }
                    now = area(at[0] - reach, at[1] - reach, 2 * reach, 2 * reach);
                }
                emberDirty[i] = now;
                Rectangle dirty = before == null ? now : now == null ? before : before.union(now);
                if (dirty != null) {
                    paintImmediately(dirty);
                }
            }
            playButton.animate();
            if (statusDot == null) {
                repaint(area(Mock.BAR_X - 20, Mock.STATUS_DOT_Y - 20, Mock.STATUS_DOT + 40, Mock.STATUS_DOT + 40));
            }
        }

        /** The Swing-pixel rectangle that covers the mockup rectangle (x, y, w, h). */
        private Rectangle area(double x, double y, double w, double h) {
            int left = (int) Math.floor(x * s);
            int top = (int) Math.floor(y * s);
            return new Rectangle(left, top, (int) Math.ceil((x + w) * s) - left, (int) Math.ceil((y + h) * s) - top);
        }

        /** Where ember {@code i} is at {@code time}: fills {@code at} with {x, y, opacity} (mockup px),
         *  or returns false if it isn't on screen yet (animation-delay). @keyframes rise:
         *
         *  <pre>
         *  0%   { transform: translateY(0) translateX(0); opacity: 0 }      8% { opacity: .9 }
         *  85%  { opacity: .5 }    100% { transform: translateY(-112vh) translateX(var(--drift)); opacity: 0 }
         *  </pre> */
        private boolean emberAt(int i, double time, double[] at) {
            double[] e = embers[i];
            double age = time - e[1];
            if (age < 0) {
                return false;
            }
            double p = age / e[2] % 1;
            // left: N%; bottom: -6%; a 5px dot. The mockup's viewport is a little taller than its window,
            // so its 112vh carries a dot from below the bottom edge to clear of the top one - as here.
            at[0] = Mock.IN_X + e[0] * Mock.IN_W + 2.5 + e[3] * p;
            at[1] = Mock.IN_Y + Mock.IN_H * 1.06 - 2.5 - Mock.H * 1.16 * p;
            if (p < 0.08) {
                at[2] = 0.9 * p / 0.08;
            } else if (p < 0.85) {
                at[2] = 0.9 - 0.4 * (p - 0.08) / 0.77;
            } else {
                at[2] = 0.5 * (1 - p) / 0.15;
            }
            return true;
        }

        /** Whether the area being repainted (g2's clip) reaches the mockup rectangle (x, y, w, h) - most
         *  repaints are an ember's few pixels, no point laying out every label of the screen for those. */
        private boolean dirty(Graphics2D g2, double x, double y, double w, double h) {
            return g2.hitClip((int) Math.floor(x), (int) Math.floor(y), (int) Math.ceil(w) + 1, (int) Math.ceil(h) + 1);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            hints(g2);
            g2.scale(s, s);
            ensureLayers(g2.getTransform().getScaleX());

            boolean home = view == View.HOME;
            blit(g2, backdrop, 1F);
            if (motion) {
                paintEmbers(g2, false);
            }
            if (home) {
                paintLogo(g2);
            }

            blit(g2, sidebarGlass, 1F);
            if (session != null) {
                blit(g2, pillGlass, 1F);
            }
            if (home) {
                for (int i = 0; i < linkGlass.length; i++) {
                    // (the glow of a hovered pill - not in the mockup, a still has no hover - then the pill)
                    blit(g2, linkGlow[i], viewFade * links[i].hover.value());
                    blit(g2, linkGlass[i], viewFade);
                }
            } else {
                for (Sprite glass : pageGlass) {
                    blit(g2, glass, viewFade);
                }
            }
            if (motion) {
                paintEmbers(g2, true);
            }

            topBarZone.paint(g2, 1F);
            sidebarZone.paint(g2, 1F);
            (home ? taglineZone : pageZone).paint(g2, viewFade);
            pageInkKept[view.ordinal()] = home ? null : pageZone.sprite;
            bottomBarZone.paint(g2, 1F);
            paintStatusDot(g2);
            g2.dispose();
        }

        /** A rectangle of the card whose content - vector text, icons, hairlines - rarely changes:
         *  painted once into a sprite and blitted from then on, so that the dozens of small repaints the
         *  embers cause every second never have to rasterize a single glyph. refresh() throws the
         *  sprites away. */
        private final class Zone {

            private final java.util.function.Consumer<Graphics2D> painter;
            private double x;
            private double y;
            private double w;
            private double h;
            private Sprite sprite;

            Zone(java.util.function.Consumer<Graphics2D> painter) {
                this.painter = painter;
            }

            void bounds(double x, double y, double w, double h) {
                this.x = x;
                this.y = y;
                this.w = w;
                this.h = h;
                sprite = null;
            }

            void paint(Graphics2D g2, float opacity) {
                if (!dirty(g2, x, y, w, h)) {
                    return;
                }
                if (sprite == null) {
                    sprite = render(g2.getTransform().getScaleX(), x, y, w, h, painter);
                }
                blit(g2, sprite, opacity);
            }
        }

        /** Runs {@code painter} - which draws in mockup coordinates, like everything here - into a new
         *  sprite covering the mockup rectangle (x, y, w, h). */
        Sprite render(double k, double x, double y, double w, double h,
            java.util.function.Consumer<Graphics2D> painter) {
            int left = (int) Math.floor(x * k);
            int top = (int) Math.floor(y * k);
            int right = (int) Math.ceil((x + w) * k);
            int bottom = (int) Math.ceil((y + h) * k);
            BufferedImage scratch = new BufferedImage(right - left, bottom - top, BufferedImage.TYPE_INT_ARGB_PRE);
            Graphics2D g = scratch.createGraphics();
            hints(g);
            g.translate(-left, -top);
            g.scale(k, k);
            painter.accept(g);
            g.dispose();
            return new Sprite(screenImage(scratch), left, top);
        }

        /** .window { border: 1px solid rgba(255,170,100,.14) } over the window's black background - on
         *  top of the children too, like a real border. */
        @Override
        protected void paintChildren(Graphics g) {
            super.paintChildren(g);
            Graphics2D g2 = (Graphics2D) g.create();
            hints(g2);
            g2.scale(s, s);
            // Skipped when the area being repainted (an ember's few pixels, most of the time) is clear of
            // it - rounded corners included.
            Rectangle clip = g2.getClipBounds();
            if (clip == null || !rr(2, 2, Mock.W - 4, Mock.H - 5, Mock.RADIUS - 2).contains(clip)) {
                double k = g2.getTransform()
                    .getScaleX();
                border(g2, snapBox(0, 0, Mock.W, Mock.H, k), Mock.RADIUS, hairline(k), new Color(36, 24, 14));
            }
            g2.dispose();
        }

        /** .embers: 26 dots rising from below the bottom edge to above the top one, fading in and out
         *  (@keyframes rise). With {@code behindGlass} only the ones passing behind a frosted panel are
         *  drawn, blurred and dimmed, clipped to that panel - the mockup's backdrop-filter does that to
         *  them for free. */
        private void paintEmbers(Graphics2D g2, boolean behindGlass) {
            AffineTransform mock = g2.getTransform();
            Composite composite = g2.getComposite();
            double k = mock.getScaleX();
            double reach = (behindGlass ? emberSoftSize : ember.getWidth()) / k / 2;
            double[] at = new double[3];
            for (int i = 0; i < embers.length; i++) {
                // (2px of margin: placed between two pixels, a sprite bleeds onto one more of them)
                if (!emberAt(i, frameTime, at)
                    || !dirty(g2, at[0] - reach - 2, at[1] - reach - 2, 2 * reach + 4, 2 * reach + 4)) {
                    continue;
                }
                if (!behindGlass) {
                    g2.setTransform(new AffineTransform());
                    drawEmber(g2, mock, ember, at[0], at[1], (float) at[2]);
                    g2.setTransform(mock);
                    continue;
                }
                Rectangle2D.Double around =
                    new Rectangle2D.Double(at[0] - reach, at[1] - reach, 2 * reach, 2 * reach);
                Rectangle2D.Double roomy =
                    new Rectangle2D.Double(around.x - 2, around.y - 2, around.width + 4, around.height + 4);
                for (int glass = 0; glass < glassShapes.length; glass++) {
                    if (glassShapes[glass].intersects(around)) {
                        float opacity = (float) at[2] * glassTransmission[glass];
                        g2.setTransform(new AffineTransform());
                        if (glassShapes[glass].contains(roomy)) {
                            // Well inside the panel there is nothing to cut out: the sprite as it is.
                            drawEmber(g2, mock, emberSoftSprite, at[0], at[1], opacity);
                        } else {
                            drawEmberBehind(g2, mock, glassMasks[glass], at[0], at[1], opacity);
                        }
                        g2.setTransform(mock);
                    }
                }
            }
            g2.setComposite(composite);
        }

        private void drawEmber(Graphics2D g2, AffineTransform mock, BufferedImage image, double x, double y,
            float opacity) {
            double k = mock.getScaleX();
            g2.setComposite(AlphaComposite.SrcOver.derive(Math.max(0F, Math.min(1F, opacity))));
            g2.drawImage(
                image,
                AffineTransform.getTranslateInstance(
                    mock.getTranslateX() + x * k - image.getWidth() / 2.0,
                    mock.getTranslateY() + y * k - image.getHeight() / 2.0),
                null);
        }

        /** An ember seen through a frosted panel: its blurred self, cut out by the panel's mask. Worked
         *  out pixel by pixel here rather than left to Java2D: g2.clip(shape) gives a jagged edge - and
         *  one that depends on what else is being repainted, so a glass corner would flicker as an ember
         *  passes behind it - and composing sprite and mask with AlphaComposite goes through Java2D's
         *  slowest loops, which shows on a page: most of it is glass, most embers are behind some. */
        private void drawEmberBehind(Graphics2D g2, AffineTransform mock, Mask mask, double x, double y,
            float opacity) {
            double k = mock.getScaleX();
            int size = emberSoftSize;
            int stride = size + 1;
            double left = x * k - size / 2.0;
            double top = y * k - size / 2.0;
            int originX = (int) Math.floor(left);
            int originY = (int) Math.floor(top);
            // The part of the pixels the ember can reach that lies on the panel.
            int x0 = Math.max(0, mask.x - originX);
            int y0 = Math.max(0, mask.y - originY);
            int x1 = Math.min(stride, mask.x + mask.w - originX);
            int y1 = Math.min(stride, mask.y + mask.h - originY);
            if (x0 >= x1 || y0 >= y1) {
                return;
            }
            if (emberScratch == null || emberScratch.getWidth() != stride) {
                emberScratch = new BufferedImage(stride, stride, BufferedImage.TYPE_INT_ARGB_PRE);
                emberScratchPixels = Fx.pixels(emberScratch);
            }
            // The ember sits between pixels: each pixel gets a share of four of the sprite's own.
            float fx = (float) (left - originX);
            float fy = (float) (top - originY);
            float strength = Math.max(0F, Math.min(1F, opacity)) / 255F;
            float[] soft = emberSoft;
            int red = EMBER_BRIGHT.getRed();
            int green = EMBER_BRIGHT.getGreen();
            int blue = EMBER_BRIGHT.getBlue();
            for (int py = y0; py < y1; py++) {
                int maskRow = (py + originY - mask.y) * mask.w + originX - mask.x;
                for (int px = x0; px < x1; px++) {
                    float here = px < size && py < size ? soft[py * size + px] : 0F;
                    float leftOf = px > 0 && py < size ? soft[py * size + px - 1] : 0F;
                    float above = px < size && py > 0 ? soft[(py - 1) * size + px] : 0F;
                    float corner = px > 0 && py > 0 ? soft[(py - 1) * size + px - 1] : 0F;
                    float sprite = (1 - fy) * ((1 - fx) * here + fx * leftOf) + fy * ((1 - fx) * above + fx * corner);
                    float alpha = sprite * (mask.coverage[maskRow + px] & 0xFF) * strength;
                    // (premultiplied, like the image they go into)
                    emberScratchPixels[py * stride + px] = Math.round(255 * alpha) << 24
                        | Math.round(red * alpha) << 16 | Math.round(green * alpha) << 8 | Math.round(blue * alpha);
                }
            }
            int cornerX = (int) Math.round(mock.getTranslateX()) + originX;
            int cornerY = (int) Math.round(mock.getTranslateY()) + originY;
            g2.setComposite(AlphaComposite.SrcOver);
            g2.drawImage(
                emberScratch,
                cornerX + x0,
                cornerY + y0,
                cornerX + x1,
                cornerY + y1,
                x0,
                y0,
                x1,
                y1,
                null);
        }

        /** {@code shape} (mockup coordinates) as a mask at {@code k} device pixels per mockup px. */
        private Mask mask(Shape shape, double k) {
            Rectangle2D bounds = shape.getBounds2D();
            int x0 = (int) Math.floor(bounds.getMinX() * k);
            int y0 = (int) Math.floor(bounds.getMinY() * k);
            int w = (int) Math.ceil(bounds.getMaxX() * k) - x0;
            int h = (int) Math.ceil(bounds.getMaxY() * k) - y0;
            float[] coverage = silhouette(w, h, k, -x0, -y0, shape);
            byte[] bytes = new byte[coverage.length];
            for (int i = 0; i < bytes.length; i++) {
                bytes[i] = (byte) Math.round(255 * coverage[i]);
            }
            return new Mask(x0, y0, w, h, bytes);
        }

        /** .logo-wrap, drop shadows included (they're baked into the sprite) - zoomed around its center
         *  while the mouse is over it (see HoverLogo). */
        private void paintLogo(Graphics2D g2) {
            if (logoZoom == 1F) {
                blit(g2, logo, viewFade);
                return;
            }
            AffineTransform mock = g2.getTransform();
            double k = mock.getScaleX();
            double centerX = mock.getTranslateX() + Mock.CONTENT_CX * k;
            double centerY = mock.getTranslateY() + (logoTop + logoH / 2) * k;
            AffineTransform zoom = new AffineTransform();
            zoom.translate(centerX, centerY);
            zoom.scale(logoZoom, logoZoom);
            zoom.translate(mock.getTranslateX() + logo.x - centerX, mock.getTranslateY() + logo.y - centerY);
            Composite composite = g2.getComposite();
            g2.setTransform(new AffineTransform());
            g2.setComposite(AlphaComposite.SrcOver.derive(viewFade));
            g2.drawImage(logo.image, zoom, null);
            g2.setComposite(composite);
            g2.setTransform(mock);
        }

        private void paintTopBar(Graphics2D g2) {
            double k = g2.getTransform()
                .getScaleX();
            paintBrand(g2);
            if (session != null) {
                paintAvatar(g2, k);
            }
            paintBell(g2, k, bell.hovered);
        }

        void paintBrand(Graphics2D g2) {
            // .brand-mark: the flame, filled with its own bottom-left to top-right gradient
            AffineTransform mock = iconSpace(g2, Mock.BRAND_X, Mock.BRAND_Y, Mock.BRAND_MARK);
            g2.setPaint(
                new LinearGradientPaint(
                    6,
                    20,
                    18,
                    2,
                    new float[] {0F, 0.55F, 1F},
                    new Color[] {EMBER_DEEP, EMBER, new Color(0xFF, 0xD1, 0x99)}));
            g2.fill(Icons.FLAME);
            g2.setTransform(mock);

            // .brand-words { font: 800 12.5px Cinzel; letter-spacing: .08em } FURY / MC
            double wordsX = Mock.BRAND_X + Mock.BRAND_MARK + Mock.BRAND_GAP;
            draw(g2, label("FURY", brandFont, 1, kerningFury), wordsX, Mock.BRAND_BASELINE_1, INK);
            draw(g2, label("MC", brandFont, 1, kerningMc), wordsX, Mock.BRAND_BASELINE_2, EMBER_BRIGHT);
        }

        private void paintAvatar(Graphics2D g2, double k) {
            // .avatar { 26px; background: radial-gradient(circle at 32% 28%, #ffb27a, ember 55%, ember-deep);
            // border: 1px solid rgba(255,200,150,.5) } + the pseudo's initial in Cinzel. The pill behind it
            // is one of the glass sprites.
            Rectangle2D.Double avatar = snapBox(pillX + 7, Mock.PILL_Y + 7, 26, 26, k);
            g2.setPaint(
                new RadialGradientPaint(
                    new Point2D.Double(avatar.x + 1 + 0.32 * 24, avatar.y + 1 + 0.28 * 24),
                    23.77F,
                    new float[] {0F, 0.55F, 1F},
                    new Color[] {new Color(0xFF, 0xB2, 0x7A), EMBER, EMBER_DEEP}));
            g2.fill(rr(avatar, 13));
            border(g2, avatar, 13, hairline(k), new Color(255, 200, 150, 128));

            String pseudo = pseudoField.getText()
                .trim();
            if (!pseudo.isEmpty()) {
                String initial = pseudo.substring(0, pseudo.offsetByCodePoints(0, 1))
                    .toUpperCase();
                Font font = avatarFont.canDisplayUpTo(initial) < 0 ? avatarFont : new Font(Font.DIALOG, Font.BOLD, 11);
                Label letter = label(initial, font, 0);
                draw(g2, letter, pillX + 20 - letter.width / 2, Mock.PILL_Y + 23.5, new Color(0x2A, 0x0E, 0x09));
            }
        }

        void paintBell(Graphics2D g2, double k, boolean hovered) {
            // .winctl .icon-btn { opacity: .68 } :hover { opacity: 1 } - the bell, and its
            // .notif-dot::after { top: -2px; right: -2px; width: 6px; height: 6px; background: ember-bright;
            // box-shadow: 0 0 6px 1px rgba(255,148,82,.9) }. Minimize and close paint themselves.
            float opacity = hovered ? 1F : 0.68F;
            strokeIcon(g2, Icons.BELL, Mock.BELL_X, Mock.ICON_Y, Mock.ICON, 2, alpha(INK, opacity), true);
            blit(g2, bellGlow, opacity);
            g2.setColor(alpha(EMBER_BRIGHT, opacity));
            g2.fill(rr(snapBox(Mock.BELL_X + Mock.ICON - 4, Mock.ICON_Y - 2, 6, 6, k), 3));
        }

        private void paintSidebar(Graphics2D g2) {
            double k = g2.getTransform()
                .getScaleX();
            // .nav-item.active { background: rgba(255,90,43,.14); box-shadow: 0 0 0 1px
            // rgba(255,146,66,.25) inset } and the glowing bar that sticks out to its left
            // (::before { left: -18px; width: 3px; height: 20px; border-radius: 3px }) - on Accueil in the
            // mockup, here on whichever screen is showing (navMarker slides from one slot to the next).
            double y = Mock.NAV_Y[0] + navMarker * (Mock.NAV_Y[1] - Mock.NAV_Y[0]);
            Rectangle2D.Double tile = snapBox(Mock.NAV_X, y, Mock.NAV, Mock.NAV, k);
            g2.setColor(new Color(255, 90, 43, 36));
            g2.fill(rr(tile, 11));
            border(g2, tile, 11, hairline(k), new Color(255, 146, 66, 64));
            Rectangle2D.Double bar = snapBox(Mock.NAV_X - 18, y + 9, 3, 20, k);
            // (the glow was rendered around the bar's first position: move it by whole pixels)
            int moved = (int) Math.round((bar.y - snapBox(Mock.NAV_X - 18, Mock.NAV_Y[0] + 9, 3, 20, k).y) * k);
            blit(g2, new Sprite(navGlow.image, navGlow.x, navGlow.y + moved), 1F);
            g2.setColor(EMBER_BRIGHT);
            g2.fill(rr(bar, 1.5));
        }

        private void paintTagline(Graphics2D g2) {
            double baseline = taglineTop + Mock.TAGLINE_BASELINE;
            for (List<Run> line : taglineLines) {
                double width = 0;
                for (Run run : line) {
                    width += run.label.width;
                }
                double x = Mock.CONTENT_CX - width / 2;
                for (Run run : line) {
                    draw(g2, run.label, x, baseline, run.color);
                    x += run.label.width;
                }
                baseline += Mock.TAGLINE_LINE;
            }
        }

        /** .status-dot { 8px; box-shadow: 0 0 8px 2px } - green/red reflect the real ServerStatusPinger
         *  result, ember means "still checking" (or an update/launch step in progress) and is the only
         *  one that pulses: online and offline are settled facts, shown steady like in the mockup. Drawn
         *  live rather than as part of the bottom bar's zone, precisely because it can pulse. */
        private void paintStatusDot(Graphics2D g2) {
            if (!dirty(g2, Mock.BAR_X - 20, Mock.STATUS_DOT_Y - 20, Mock.STATUS_DOT + 40, Mock.STATUS_DOT + 40)) {
                return;
            }
            int state = statusDot == null ? 0 : statusDot ? 1 : 2;
            Color color = state == 0 ? EMBER_BRIGHT : state == 1 ? ONLINE_GREEN : OFFLINE_RED;
            float pulse = 1F;
            if (state == 0 && motion) {
                pulse = (float) (0.675 + 0.325 * Math.cos(frameTime * 2 * Math.PI / 1.7));
            }
            double k = g2.getTransform()
                .getScaleX();
            blit(g2, dotGlow[state], pulse);
            g2.setColor(alpha(color, pulse));
            g2.fill(
                rr(
                    snapBox(Mock.BAR_X, Mock.STATUS_DOT_Y, Mock.STATUS_DOT, Mock.STATUS_DOT, k),
                    Mock.STATUS_DOT / 2));
        }

        private void paintBottomBar(Graphics2D g2) {
            double k = g2.getTransform()
                .getScaleX();

            // .status-text { font: 600 12px Rajdhani; letter-spacing: .16em } b { font-weight: 700 }
            double x = Mock.BAR_X + Mock.STATUS_DOT + Mock.STATUS_GAP;
            Label primary =
                fitted(statusPrimary, statusPrimaryStrong ? statusStrongFont : statusFont, Mock.BAR_RIGHT - x);
            draw(g2, primary, x, Mock.STATUS_BASELINE, statusPrimaryColor);
            if (statusSecondary != null) {
                x += primary.width + Mock.STATUS_GAP;
                Label separator = label("•", statusSepFont, 0);
                draw(g2, separator, x, Mock.STATUS_SEP_BASELINE, INK_FAINT);
                x += separator.width + Mock.STATUS_GAP;
                draw(g2, label(statusSecondary, statusFont, 1.92), x, Mock.STATUS_BASELINE, INK_DIM);
            }

            // .play-btn { box-shadow: 0 14px 30px -10px rgba(255,80,30,.35), 0 0 0 1px rgba(0,0,0,.4) } - the
            // button itself is a child and paints over the middle of these.
            Rectangle2D.Double play = snapBox(Mock.BAR_X, Mock.PLAY_Y, Mock.PLAY_W, Mock.PLAY_H, k);
            double line = hairline(k);
            Rectangle2D.Double ring =
                new Rectangle2D.Double(play.x - line, play.y - line, play.width + 2 * line, play.height + 2 * line);
            border(g2, ring, Mock.PLAY_RADIUS + line, line, new Color(0, 0, 0, 102));
            blit(g2, playGlow, 1F);

            // .version-row { font-size: 11px; letter-spacing: .04em } - the real launcher version, and the
            // real deployed content version once a manifest has been fetched (see rememberManifest).
            x = Mock.BAR_X;
            x = versionRun(g2, "Launcher ", false, x);
            x = versionRun(g2, "v" + LAUNCHER_VERSION, true, x);
            String build = contentVersion;
            if (build != null) {
                x = versionRun(g2, " · build ", false, x);
                versionRun(g2, "v" + build, true, x);
            }
        }

        private double versionRun(Graphics2D g2, String text, boolean strong, double x) {
            Label run = label(text, strong ? versionStrongFont : versionFont, 0.44);
            draw(g2, run, x, Mock.VERSION_BASELINE, strong ? INK_DIM : INK_FAINT);
            return x + run.width;
        }

        /** The status row normally holds "SERVEUR EN LIGNE • N JOUEURS", but it doubles as the slot for
         *  update/launch/error messages (see refreshStatusRow) and those can be long: tighten the
         *  letter-spacing first, then cut with an ellipsis, rather than run into the logo. */
        private Label fitted(String text, Font font, double maxWidth) {
            Label label = label(text, font, 1.92);
            if (label.width <= maxWidth) {
                return label;
            }
            label = label(text, font, 0.6);
            String cut = text;
            while (label.width > maxWidth && cut.length() > 1) {
                cut = cut.substring(0, cut.length() - 1);
                label = label(cut.trim() + "…", font, 0.6);
            }
            return label;
        }

        // ---- pre-rendered layers ------------------------------------------------------------------

        private BufferedImage newImage(int w, int h, boolean translucent) {
            GraphicsConfiguration gc = getGraphicsConfiguration();
            if (gc != null) {
                return gc.createCompatibleImage(w, h, translucent ? Transparency.TRANSLUCENT : Transparency.OPAQUE);
            }
            return new BufferedImage(w, h, translucent ? BufferedImage.TYPE_INT_ARGB_PRE : BufferedImage.TYPE_INT_RGB);
        }

        /** A scratch image copied into one in the screen's own pixel format - the kind Java2D blits
         *  fastest (and keeps on the graphics card where it can), which matters for pictures drawn 30
         *  times a second. */
        private BufferedImage screenImage(BufferedImage scratch) {
            BufferedImage image =
                newImage(scratch.getWidth(), scratch.getHeight(), scratch.getTransparency() != Transparency.OPAQUE);
            Graphics2D g = image.createGraphics();
            g.setComposite(AlphaComposite.Src);
            g.drawImage(scratch, 0, 0, null);
            g.dispose();
            return image;
        }

        /** (Re)builds whatever is out of date. {@code k} is device pixels per mockup pixel: the window
         *  scale times the screen's own scaling (125%, 150%...), so the layers are always rendered at the
         *  resolution they'll be shown at - moving the window to a screen with another scaling rebuilds
         *  them. */
        private void ensureLayers(double k) {
            int w = (int) Math.ceil(Mock.W * k - 1e-6);
            int h = (int) Math.ceil(Mock.H * k - 1e-6);
            if (backgroundSource == null) {
                loadArtwork();
                doLayout();
            }
            String layout = w + "x" + h + "/" + logoTop + "/" + logoH + "/" + linkBoxes[0] + linkBoxes[2];
            double line = hairline(k);
            Rectangle2D.Double sidebar = snapBox(Mock.SIDEBAR_X, Mock.SIDEBAR_Y, Mock.SIDEBAR_W, Mock.SIDEBAR_H, k);
            if (backdrop == null || Math.abs(k - layersDensity) > 1e-6 || !layout.equals(layersLayout)) {
                layersDensity = k;
                layersLayout = layout;
                backdrop = new Sprite(buildBackdrop(w, h, k), 0, 0);
                logo = buildLogo(k);

                // .sidebar { background: linear-gradient(180deg, rgba(10,5,4,.55), rgba(8,4,3,.72));
                //            border-right: 1px solid rgba(255,170,100,.10); backdrop-filter: blur(6px) }
                sidebarGlass = buildGlass(k, backdrop.image, 0, 0, sidebar, 6, g -> {
                    g.setPaint(
                        cssGradient(
                            sidebar,
                            180,
                            new float[] {0F, 1F},
                            new Color[] {new Color(10, 5, 4, 140), new Color(8, 4, 3, 184)}));
                    g.fill(sidebar);
                    g.setColor(new Color(255, 170, 100, 26));
                    g.fill(new Rectangle2D.Double(sidebar.getMaxX() - line, sidebar.y, line, sidebar.height));
                });
                sidebarMask = mask(sidebar, k);

                // The link pills blur what is behind them - which includes the logo's drop shadow, so
                // their backdrop is the background with the logo already on it.
                Rectangle2D row = linkBoxes[0].createUnion(linkBoxes[2]);
                int rowX = (int) Math.floor(row.getMinX() * k) - 2;
                int rowY = (int) Math.floor(row.getMinY() * k) - 2;
                BufferedImage behindLinks = new BufferedImage(
                    (int) Math.ceil(row.getMaxX() * k) + 2 - rowX,
                    (int) Math.ceil(row.getMaxY() * k) + 2 - rowY,
                    BufferedImage.TYPE_INT_RGB);
                Graphics2D g = behindLinks.createGraphics();
                g.drawImage(backdrop.image, -rowX, -rowY, null);
                g.drawImage(logo.image, logo.x - rowX, logo.y - rowY, null);
                g.dispose();
                for (int i = 0; i < links.length; i++) {
                    // .link-btn { background: rgba(255,255,255,.05); border: 1px solid rgba(255,255,255,.10);
                    //             border-radius: 9px; backdrop-filter: blur(8px) }
                    // .link-btn.accent { background: linear-gradient(135deg, rgba(255,90,43,.28),
                    //             rgba(126,24,15,.28)); border: 1px solid rgba(255,148,82,.35) }
                    Rectangle2D.Double box = linkBox(i, k);
                    boolean accent = links[i].accent;
                    Shape pill = rr(box, Mock.LINK_RADIUS);
                    linkGlass[i] = buildGlass(k, behindLinks, rowX, rowY, pill, 8, g2 -> {
                        g2.setPaint(
                            accent
                                ? cssGradient(
                                    box,
                                    135,
                                    new float[] {0F, 1F},
                                    new Color[] {new Color(255, 90, 43, 71), new Color(126, 24, 15, 71)})
                                : new Color(255, 255, 255, 13));
                        g2.fill(pill);
                        border(
                            g2,
                            box,
                            Mock.LINK_RADIUS,
                            line,
                            accent ? new Color(255, 148, 82, 89) : new Color(255, 255, 255, 26));
                    });
                    // What a hovered pill lights up around itself (see LinkPill): an ember halo for
                    // Boutique, a fainter pale one for the other two.
                    Color halo = accent ? new Color(255, 96, 40, 150) : new Color(255, 214, 190, 56);
                    linkGlow[i] = buildShadow(k, pill, 8, halo);
                    linkMasks[i] = mask(pill, k);
                }

                // .nav-item.active::before { box-shadow: 0 0 10px 1px rgba(255,148,82,.8) }
                Rectangle2D.Double bar = snapBox(Mock.NAV_X - 18, Mock.NAV_Y[0] + 9, 3, 20, k);
                navGlow = buildShadow(
                    k,
                    rr(bar.x - 1, bar.y - 1, bar.width + 2, bar.height + 2, 2.5),
                    5,
                    new Color(255, 148, 82, 204));
                // .play-btn { box-shadow: 0 14px 30px -10px rgba(255,80,30,.35) }: the button's box pulled
                // in by 10px, dropped by 14px, blurred
                playGlow = buildShadow(
                    k,
                    new Rectangle2D.Double(
                        Mock.BAR_X + 10,
                        Mock.PLAY_Y + 10 + 14,
                        Mock.PLAY_W - 20,
                        Mock.PLAY_H - 20),
                    15,
                    new Color(255, 80, 30, 89));
                // .notif-dot::after { top: -2px; right: -2px; 6px; box-shadow: 0 0 6px 1px rgba(255,148,82,.9) }
                bellGlow = buildShadow(
                    k,
                    new Ellipse2D.Double(Mock.BELL_X + Mock.ICON - 5, Mock.ICON_Y - 3, 8, 8),
                    3,
                    new Color(255, 148, 82, 230));
                // .status-dot { box-shadow: 0 0 8px 2px rgba(73,209,124,.7) } - and its ember/red siblings
                Color[] dotColors = {EMBER_BRIGHT, ONLINE_GREEN, OFFLINE_RED};
                for (int i = 0; i < dotGlow.length; i++) {
                    dotGlow[i] = buildShadow(
                        k,
                        new Ellipse2D.Double(Mock.BAR_X - 2, Mock.STATUS_DOT_Y - 2, 12, 12),
                        4,
                        alpha(dotColors[i], 0.7));
                }
                float[] dot = emberCoverage(k, 0, 0);
                int dotSize = (int) Math.round(Math.sqrt(dot.length));
                ember = tinted(dot, dotSize, dotSize, EMBER_BRIGHT);
                // (through glass an ember is faint, and what it draws is bigger: its sprite stops where
                // the blur's tail drops under what a screen can show - 1.6 sigma further out, not 3)
                emberSoft = emberCoverage(k, 8, 1.6);
                emberSoftSize = (int) Math.round(Math.sqrt(emberSoft.length));
                emberSoftSprite = tinted(emberSoft, emberSoftSize, emberSoftSize, EMBER_BRIGHT);
                pillGlassLayout = null;
                glassLayout = null;
                // (made now rather than when a page first asks for it: this runs behind the loading
                // card, a click on the nav rail should not have to wait for it)
                frost = frosted(k);
                pageGlassKept.clear();
                for (Zone zone : zones) {
                    zone.sprite = null;
                }
                pageZone.sprite = null;
                java.util.Arrays.fill(pageInkKept, null);
            }

            String pillLayout = pillX + "/" + pillW;
            if (!pillLayout.equals(pillGlassLayout)) {
                pillGlassLayout = pillLayout;
                // .profile-pill { background: rgba(17,9,8,.60); border: 1px solid rgba(255,146,66,.16);
                //                 border-radius: 999px; backdrop-filter: blur(10px) }
                Rectangle2D.Double box = snapBox(pillX, Mock.PILL_Y, pillW, Mock.PILL_H, k);
                Shape pill = rr(box, Mock.PILL_H / 2);
                pillShape = pill;
                pillGlass = buildGlass(k, backdrop.image, 0, 0, pill, 10, g -> {
                    g.setColor(new Color(17, 9, 8, 153));
                    g.fill(pill);
                    border(g, box, Mock.PILL_H / 2, line, new Color(255, 146, 66, 41));
                });
                pillMask = mask(pill, k);
            }

            // The frosted panels of the screen being shown: the rail and the profile pill always, then
            // either the home column's three link pills or the cards of the current page.
            boolean pillShown = session != null;
            String panels = pillLayout + "/" + pageCardsKey + "/" + pillShown;
            if (!panels.equals(glassLayout)) {
                glassLayout = panels;
                List<Shape> shapes = new ArrayList<>();
                List<Mask> masks = new ArrayList<>();
                shapes.add(sidebar);
                masks.add(sidebarMask);
                if (pillShown) {
                    shapes.add(pillShape);
                    masks.add(pillMask);
                }
                // An ember behind a panel is dimmed by that panel's tint: a lot by the dark sidebar, pill
                // and cards, hardly at all by the near-clear link pills.
                float[] transmission = new float[2 + Math.max(links.length, pageCards.size())];
                transmission[0] = 0.36F;
                if (pillShown) {
                    transmission[1] = 0.4F;
                }
                pageGlass.clear();
                if (view == View.HOME) {
                    for (int i = 0; i < links.length; i++) {
                        transmission[shapes.size()] = links[i].accent ? 0.72F : 0.95F;
                        shapes.add(rr(linkBox(i, k), Mock.LINK_RADIUS));
                        masks.add(linkMasks[i]);
                    }
                } else {
                    Panels kept = pageGlassKept.get(pageCardsKey);
                    if (kept == null) {
                        if (pageGlassKept.size() >= 8) {
                            pageGlassKept.clear();
                        }
                        kept = buildPageGlass(k);
                        pageGlassKept.put(pageCardsKey, kept);
                    }
                    pageGlass.addAll(kept.glass);
                    masks.addAll(kept.masks);
                    for (RoundRectangle2D.Double card : pageCards) {
                        transmission[shapes.size()] = 0.34F;
                        shapes.add(rr(snapBox(card.x, card.y, card.width, card.height, k), card.arcwidth / 2));
                    }
                }
                glassShapes = shapes.toArray(new Shape[0]);
                glassTransmission = transmission;
                glassMasks = masks.toArray(new Mask[0]);
            }
        }

        /** The glass of the current page's cards - the mockup's own panel recipe (.profile-pill: dark
         *  tint, ember hairline, backdrop-filter: blur(10px)), a touch darker: these hold paragraphs,
         *  and sit on the bright side of the artwork. Unlike the main screen's panels, which each blur
         *  their own piece of backdrop exactly as the browser does, the cards share one blurred copy of
         *  the whole backdrop (see frosted): there can be seven of them, and a page has to come up at
         *  once. */
        private Panels buildPageGlass(double k) {
            BufferedImage behind = frost;
            double line = hairline(k);
            Rectangle2D.Double whole = new Rectangle2D.Double(0, 0, behind.getWidth() / k, behind.getHeight() / k);
            Panels panels = new Panels();
            for (RoundRectangle2D.Double card : pageCards) {
                Rectangle2D.Double box = snapBox(card.x, card.y, card.width, card.height, k);
                double radius = card.arcwidth / 2;
                Shape shape = rr(box, radius);
                panels.glass.add(render(k, box.x, box.y, box.width, box.height, g -> {
                    g.setPaint(new TexturePaint(behind, whole));
                    g.fill(shape);
                    g.setColor(new Color(17, 9, 8, 168));
                    g.fill(shape);
                    border(g, box, radius, line, new Color(255, 146, 66, 41));
                }));
                panels.masks.add(mask(shape, k));
            }
            return panels;
        }

        /** The whole backdrop, blurred by 10 mockup px. Worked out on a much smaller copy and scaled
         *  back up: at that radius the result is the same to the eye, for a fraction of the work. */
        private BufferedImage frosted(double k) {
            int w = backdrop.image.getWidth();
            int h = backdrop.image.getHeight();
            int factor = Math.max(1, (int) Math.round(10 * k / 3.5));
            int smallW = Math.max(1, w / factor);
            int smallH = Math.max(1, h / factor);
            Sprite blurred = buildGlass(
                1,
                Fx.resize(backdrop.image, smallW, smallH),
                0,
                0,
                new Rectangle2D.Double(0, 0, smallW, smallH),
                10 * k * smallW / w,
                g -> { });
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(blurred.image, 0, 0, w, h, null);
            g.dispose();
            return out;
        }

        private Rectangle2D.Double linkBox(int slot, double k) {
            Rectangle2D.Double box = linkBoxes[slot];
            return snapBox(box.x, box.y, box.width, box.height, k);
        }

        /** .bg + .vignette, i.e. everything under the embers:
         *
         *  <pre>
         *  .bg { background: linear-gradient(100deg, rgba(6,3,2,.94) 0%, rgba(6,3,2,.82) 24%,
         *                      rgba(8,4,3,.38) 48%, rgba(10,5,4,.22) 100%), url(background) center 35% / cover;
         *        filter: saturate(1.05) }
         *  .bg::after { background: radial-gradient(ellipse 70% 60% at 78% 85%, rgba(255,90,43,.16), transparent 70%) }
         *  .vignette { box-shadow: inset 0 0 160px 40px rgba(0,0,0,.55) }
         *  </pre>
         *
         *  This dark veil is the single biggest thing the previous render was missing - the artwork was
         *  shown at full brightness. */
        private BufferedImage buildBackdrop(int w, int h, double k) {
            BufferedImage scratch = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = scratch.createGraphics();
            hints(g);
            g.scale(k, k);
            // Everything is clipped to the inside of the window's border, the border itself stays black.
            Rectangle2D.Double window = snapBox(0, 0, Mock.W, Mock.H, k);
            double line = hairline(k);
            Rectangle2D.Double box = new Rectangle2D.Double(
                window.x + line,
                window.y + line,
                window.width - 2 * line,
                window.height - 2 * line);
            g.clip(box);

            // background-size: cover; background-position: center 35%
            double imageW = backgroundSource.getWidth(null);
            double imageH = backgroundSource.getHeight(null);
            double cover = Math.max(box.width / imageW, box.height / imageH);
            double drawW = imageW * cover;
            double drawH = imageH * cover;
            double drawX = box.x + (box.width - drawW) * 0.5;
            double drawY = box.y + (box.height - drawH) * 0.35;
            BufferedImage picture = Fx.halveToward(backgroundSource, drawW * k, drawH * k);
            AffineTransform placement = AffineTransform.getTranslateInstance(drawX, drawY);
            placement.scale(drawW / picture.getWidth(), drawH / picture.getHeight());
            g.drawImage(picture, placement, null);

            g.setPaint(
                cssGradient(
                    box,
                    100,
                    new float[] {0F, 0.24F, 0.48F, 1F},
                    new Color[] {new Color(6, 3, 2, 240), new Color(6, 3, 2, 209), new Color(8, 4, 3, 97),
                        new Color(10, 5, 4, 56)}));
            g.fill(box);

            AffineTransform ellipse = new AffineTransform();
            ellipse.translate(box.x + 0.78 * box.width, box.y + 0.85 * box.height);
            ellipse.scale(0.70 * box.width, 0.60 * box.height);
            g.setPaint(
                new RadialGradientPaint(
                    new Point2D.Double(0, 0),
                    1F,
                    new Point2D.Double(0, 0),
                    new float[] {0F, 0.7F, 1F},
                    new Color[] {new Color(255, 90, 43, 41), new Color(255, 90, 43, 0), new Color(255, 90, 43, 0)},
                    RadialGradientPaint.CycleMethod.NO_CYCLE,
                    RadialGradientPaint.ColorSpaceType.SRGB,
                    ellipse));
            g.fill(box);
            g.dispose();

            int[] pixels = Fx.pixels(scratch);
            // The vignette is the shadow of everything outside the box pulled in by 40px, blurred by
            // 160px (sigma 80): along each axis that's one minus a gaussian's coverage of the box.
            double[] coverX = new double[w];
            double[] coverY = new double[h];
            for (int x = 0; x < w; x++) {
                coverX[x] = Fx.coverage((x + 0.5) / k, box.x + 40, box.getMaxX() - 40, 80);
            }
            for (int y = 0; y < h; y++) {
                coverY[y] = Fx.coverage((y + 0.5) / k, box.y + 40, box.getMaxY() - 40, 80);
            }
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int rgb = pixels[y * w + x];
                    double red = (rgb >> 16) & 0xFF;
                    double green = (rgb >> 8) & 0xFF;
                    double blue = rgb & 0xFF;
                    // filter: saturate(1.05), i.e. the feColorMatrix "saturate" matrix for s = 1.05
                    double r = 1.03935 * red - 0.03575 * green - 0.0036 * blue;
                    double gr = -0.01065 * red + 1.01425 * green - 0.0036 * blue;
                    double b = -0.01065 * red - 0.03575 * green + 1.0464 * blue;
                    double light = 1 - 0.55 * (1 - coverX[x] * coverY[y]);
                    pixels[y * w + x] = channel(r * light) << 16 | channel(gr * light) << 8 | channel(b * light);
                }
            }
            return screenImage(scratch);
        }

        private int channel(double value) {
            return value <= 0 ? 0 : value >= 255 ? 255 : (int) Math.round(value);
        }

        /** .logo-wrap { filter: drop-shadow(0 18px 34px rgba(0,0,0,.65)) drop-shadow(0 0 40px rgba(255,90,43,.25)) } -
         *  the logo, the black shadow of its silhouette under it, and an ember glow of both under that
         *  (the second drop-shadow applies to the result of the first). */
        private Sprite buildLogo(double k) {
            // Like any <img>, it fills its box snapped to whole device pixels.
            Rectangle2D.Double box = snapBox(Mock.CONTENT_CX - Mock.LOGO_W / 2, logoTop, Mock.LOGO_W, logoH, k);
            int logoW = (int) Math.round(box.width * k);
            int logoHeight = (int) Math.round(box.height * k);
            int[] art = Fx.pixels(Fx.resize(logoSource, logoW, logoHeight)); // ARGB, premultiplied

            double sigma1 = 17 * k;
            double sigma2 = 20 * k;
            int drop = (int) Math.round(18 * k);
            int pad = (int) Math.ceil(3 * sigma1 + 3 * sigma2) + drop + 2;
            int w = logoW + 2 * pad;
            int h = logoHeight + 2 * pad;

            float[] silhouette = new float[w * h];
            float[] shadow = new float[w * h];
            for (int y = 0; y < logoHeight; y++) {
                for (int x = 0; x < logoW; x++) {
                    float a = (art[y * logoW + x] >>> 24) / 255F;
                    silhouette[(y + pad) * w + x + pad] = a;
                    shadow[(y + pad + drop) * w + x + pad] = a;
                }
            }
            Fx.blur(shadow, w, h, sigma1);
            float[] glow = new float[w * h];
            for (int i = 0; i < glow.length; i++) {
                shadow[i] *= 0.65F;
                glow[i] = silhouette[i] + (1 - silhouette[i]) * shadow[i];
            }
            Fx.blur(glow, w, h, sigma2);

            BufferedImage scratch = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
            int[] pixels = Fx.pixels(scratch);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int i = y * w + x;
                    // Premultiplied "over", twice: the black shadow over the ember glow (255, 90, 43), then
                    // the artwork over both.
                    float glowA = (1 - shadow[i]) * glow[i] * 0.25F;
                    float a = silhouette[i];
                    int argb = a > 0 ? art[(y - pad) * logoW + x - pad] : 0;
                    float under = 1 - a;
                    pixels[i] = channel(255 * (a + under * (shadow[i] + glowA))) << 24
                        | channel(((argb >> 16) & 0xFF) + under * glowA * 255) << 16
                        | channel(((argb >> 8) & 0xFF) + under * glowA * 90) << 8
                        | channel((argb & 0xFF) + under * glowA * 43);
                }
            }
            return new Sprite(
                screenImage(scratch),
                (int) Math.round(box.x * k) - pad,
                (int) Math.round(box.y * k) - pad);
        }

        /** A frosted panel (CSS backdrop-filter: blur): the part of {@code behind} under {@code shape},
         *  blurred - edges mirrored, like the browser does, so nothing from outside the panel bleeds in -
         *  then tinted and bordered by {@code finish}, which paints in mockup coordinates.
         *  {@code behind}'s own top-left corner is at device pixel (behindX, behindY) of the card. */
        private Sprite buildGlass(double k, BufferedImage behind, int behindX, int behindY, Shape shape, double blur,
            java.util.function.Consumer<Graphics2D> finish) {
            Rectangle2D bounds = shape.getBounds2D();
            int x0 = Math.max((int) Math.floor(bounds.getMinX() * k), behindX);
            int y0 = Math.max((int) Math.floor(bounds.getMinY() * k), behindY);
            int x1 = Math.min((int) Math.ceil(bounds.getMaxX() * k), behindX + behind.getWidth());
            int y1 = Math.min((int) Math.ceil(bounds.getMaxY() * k), behindY + behind.getHeight());
            int w = x1 - x0;
            int h = y1 - y0;
            if (w <= 0 || h <= 0) {
                return null;
            }
            int[] source = behind.getRGB(x0 - behindX, y0 - behindY, w, h, null, 0, w);
            double sigma = blur * k;
            int pad = (int) Math.ceil(3 * sigma);
            int paddedW = w + 2 * pad;
            int paddedH = h + 2 * pad;
            float[][] planes = new float[3][paddedW * paddedH];
            for (int y = 0; y < paddedH; y++) {
                int sy = mirrored(y - pad, h);
                for (int x = 0; x < paddedW; x++) {
                    int rgb = source[sy * w + mirrored(x - pad, w)];
                    int i = y * paddedW + x;
                    planes[0][i] = (rgb >> 16) & 0xFF;
                    planes[1][i] = (rgb >> 8) & 0xFF;
                    planes[2][i] = rgb & 0xFF;
                }
            }
            for (float[] plane : planes) {
                Fx.blur(plane, paddedW, paddedH, sigma);
            }
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int i = (y + pad) * paddedW + x + pad;
                    source[y * w + x] =
                        0xFF000000 | channel(planes[0][i]) << 16 | channel(planes[1][i]) << 8 | channel(planes[2][i]);
                }
            }
            BufferedImage blurred = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            blurred.setRGB(0, 0, w, h, source, 0, w);

            BufferedImage image = newImage(w, h, true);
            Graphics2D g = image.createGraphics();
            hints(g);
            g.translate(-x0, -y0);
            g.setPaint(new TexturePaint(blurred, new Rectangle(x0, y0, w, h)));
            g.fill(
                AffineTransform.getScaleInstance(k, k)
                    .createTransformedShape(shape));
            g.scale(k, k);
            finish.accept(g);
            g.dispose();
            return new Sprite(image, x0, y0);
        }

        private int mirrored(int i, int n) {
            while (i < 0 || i >= n) {
                i = i < 0 ? -i - 1 : 2 * n - 1 - i;
            }
            return i;
        }

        /** A CSS box-shadow: {@code shape}'s silhouette (already grown/moved by the shadow's spread and
         *  offset), blurred by {@code sigma} = half the CSS blur radius, in {@code color}. */
        private Sprite buildShadow(double k, Shape shape, double sigma, Color color) {
            Rectangle2D bounds = shape.getBounds2D();
            double reach = 3 * sigma + 1;
            int x0 = (int) Math.floor((bounds.getMinX() - reach) * k);
            int y0 = (int) Math.floor((bounds.getMinY() - reach) * k);
            int w = (int) Math.ceil((bounds.getMaxX() + reach) * k) - x0;
            int h = (int) Math.ceil((bounds.getMaxY() + reach) * k) - y0;
            float[] coverage = silhouette(w, h, k, -x0, -y0, shape);
            Fx.blur(coverage, w, h, sigma * k);
            return new Sprite(tinted(coverage, w, h, color), x0, y0);
        }

        /** {@code shape} (mockup coordinates) rasterized as a 0..1 coverage map. */
        private float[] silhouette(int w, int h, double k, double offsetX, double offsetY, Shape shape) {
            BufferedImage mask = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = mask.createGraphics();
            hints(g);
            g.translate(offsetX, offsetY);
            g.scale(k, k);
            g.setColor(Color.WHITE);
            g.fill(shape);
            g.dispose();
            int[] pixels = Fx.pixels(mask);
            float[] coverage = new float[w * h];
            for (int i = 0; i < coverage.length; i++) {
                coverage[i] = (pixels[i] >>> 24) / 255F;
            }
            return coverage;
        }

        private BufferedImage tinted(float[] coverage, int w, int h, Color color) {
            int rgb = color.getRGB() & 0xFFFFFF;
            BufferedImage scratch = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            int[] pixels = Fx.pixels(scratch);
            for (int i = 0; i < pixels.length; i++) {
                pixels[i] = channel(coverage[i] * color.getAlpha()) << 24 | rgb;
            }
            return screenImage(scratch);
        }

        /** .ember-dot { 5px; background: ember-bright; box-shadow: 0 0 8px 2px rgba(255,148,82,.9) } as
         *  coverage (0..1), centered in a square - plus {@code extraBlur} for the copy shown through
         *  frosted glass, the square then reaching {@code tail} times that blur's sigma further out. */
        private float[] emberCoverage(double k, double extraBlur, double tail) {
            int half = (int) Math.ceil((4.5 + 3 * 4 + tail * extraBlur + 1) * k);
            int size = 2 * half + 1;
            double center = size / 2.0;
            float[] glow = silhouette(size, size, k, center, center, new Ellipse2D.Double(-4.5, -4.5, 9, 9));
            Fx.blur(glow, size, size, 4 * k);
            float[] dot = silhouette(size, size, k, center, center, new Ellipse2D.Double(-2.5, -2.5, 5, 5));
            for (int i = 0; i < dot.length; i++) {
                dot[i] = dot[i] + (1 - dot[i]) * 0.9F * glow[i];
            }
            Fx.blur(dot, size, size, extraBlur * k);
            return dot;
        }

        // ---- pages --------------------------------------------------------------------------------

        /** Switches the column right of the rail to another screen (see {@link View}): the home
         *  column's own children step aside, the page gets laid out, and its content is refreshed if
         *  what the launcher has is getting old. */
        void show(View target) {
            if (target == view) {
                return;
            }
            view = target;
            boolean home = view == View.HOME;
            for (LinkPill link : links) {
                link.setVisible(home);
                // (a component hidden under the mouse isn't told the mouse has left it)
                link.rest();
            }
            logoHotspot.setVisible(home);
            if (!home) {
                refreshPages(false);
                if (view == View.DISCORD) {
                    refreshDiscordStats();
                }
            }
            layoutPage();
            // The new screen fades in rather than popping up; the rail's marker slides to its icon.
            viewFade = motion ? 0F : 1F;
            viewClock.start();
        }

        /** What pages.json gives as the address behind link pill {@code slot} (Discord / Site Web /
         *  Boutique), null if it doesn't - or hasn't been read. */
        String linkUrl(int slot) {
            PagesContent content = pagesContent;
            if (content == null) {
                return null;
            }
            return slot == 0 ? content.discordUrl : slot == 1 ? content.siteUrl : content.shopUrl;
        }

        /** A click on a link pill: its address opens in the player's browser. With no address to go to,
         *  Discord and Boutique still lead somewhere - their own page of the launcher. */
        void followLink(int slot) {
            String url = linkUrl(slot);
            if (url != null) {
                openLink(url);
            } else if (slot != 1) {
                show(slot == 0 ? View.DISCORD : View.SHOP);
            }
        }

        /** One step of the two little animations a change of screen sets off (see show). */
        private void viewTick() {
            viewFade = Math.min(1F, viewFade + 0.12F);
            double target = view.ordinal();
            double step = motion ? 0.24 * (target - navMarker) : target - navMarker;
            navMarker = Math.abs(target - navMarker) < 0.02 ? target : navMarker + step;
            if (viewFade >= 1F && navMarker == target) {
                viewClock.stop();
            }
            sidebarZone.sprite = null;
            repaint();
        }

        /** To call when what the pages show may have changed - pages.json read, a picture or Discord's
         *  counters arrived: what was painted of them is forgotten, and the current one laid out again. */
        void contentChanged() {
            java.util.Arrays.fill(pageInkKept, null);
            layoutPage();
        }

        /** Lays the current page out, from scratch. A page is three lists: its frosted cards, what gets
         *  painted on them, and the spots that answer the mouse. */
        private void layoutPage() {
            for (PageSpot spot : spots) {
                remove(spot);
            }
            spots.clear();
            pageCards.clear();
            pageInk.clear();
            switch (view) {
                case NEWS:
                    layoutNews();
                    break;
                case SHOP:
                    layoutShop();
                    break;
                case DISCORD:
                    layoutDiscord();
                    break;
                default:
            }
            StringBuilder key = new StringBuilder(view.name());
            for (RoundRectangle2D.Double card : pageCards) {
                key.append('/')
                    .append(card.getBounds2D());
            }
            pageCardsKey = key.toString();
            for (PageSpot spot : spots) {
                add(spot);
                place(spot, spot.box.x, spot.box.y, spot.box.width, spot.box.height, 0);
            }
            pageZone.sprite = pageInkKept[view.ordinal()];
            repaint();
        }

        private void card(Rectangle2D.Double box, double radius) {
            pageCards.add(rr(box, radius));
        }

        private Rectangle2D.Double mainBox(double height) {
            return new Rectangle2D.Double(Page.X, Page.TOP, Page.MAIN_W, height);
        }

        /** One of the up to three cards stacked right of the big one. */
        private Rectangle2D.Double sideBox(int row) {
            double height = (Page.H - (Page.SIDE_ROWS - 1) * Page.GAP) / Page.SIDE_ROWS;
            return new Rectangle2D.Double(Page.SIDE_X, Page.TOP + row * (height + Page.GAP), Page.SIDE_W, height);
        }

        private void layoutNews() {
            pageInk.add(g2 -> paintHeader(g2, "JOURNAL DU SERVEUR", "ACTUALITÉS"));
            PagesContent content = pagesContent;
            if (content == null) {
                layoutUnavailable(Icons.NEWS);
                return;
            }
            if (content.news.isEmpty()) {
                notice(
                    Icons.NEWS,
                    "Aucune actualité pour le moment",
                    "Les annonces du serveur apparaîtront ici dès leur publication.",
                    null,
                    null,
                    null);
                return;
            }
            for (int i = 0; i < content.news.size(); i++) {
                NewsItem item = content.news.get(i);
                boolean featured = i == 0;
                // Only the big card shows its picture - and only once it has arrived (see RemoteImages).
                BufferedImage picture = featured ? remoteImages.get(item.imageUrl) : null;
                // The big card is as tall as the column of smaller ones beside it; on its own, as tall
                // as what it has to say.
                boolean alone = content.news.size() == 1;
                Rectangle2D.Double box =
                    !featured ? sideBox(i - 1) : mainBox(alone ? featuredHeight(item, picture != null) : Page.H);
                card(box, Page.RADIUS);
                pageInk.add(g2 -> paintNews(g2, item, box, featured, picture));
                if (item.url != null) {
                    spots.add(new PageSpot(box, PageSpot.CARD, null, null, () -> openLink(item.url)));
                }
            }
        }

        private double featuredHeight(NewsItem item, boolean picture) {
            double width = Page.MAIN_W - 2 * 24;
            double fixed = 22 + (picture ? Page.PICTURE_H : 0) + (item.tag != null || item.date != null ? 22 + 14 : 0)
                + wrap(item.title, headlineFont, 0.24, width, 2).size() * 29 + 6 + (item.url != null ? 32 : 0) + 22;
            int rows = Math.min(wrap(item.text, bodyFont, 0, width, 99).size(), (int) ((Page.H - fixed) / 22.475));
            return fixed + Math.max(0, rows) * 22.475;
        }

        private void layoutShop() {
            pageInk.add(g2 -> paintHeader(g2, "SOUTENIR LE SERVEUR", "BOUTIQUE"));
            PagesContent content = pagesContent;
            if (content == null) {
                layoutUnavailable(Icons.SHOP);
                return;
            }
            if (content.shopUrl != null) {
                // Top right, level with the title: straight to the web shop.
                String text = "Ouvrir la boutique";
                double width = label(text, linkFont, 0.27).width - 0.27 + 8 + 14 + 2 * Mock.LINK_PAD;
                Rectangle2D.Double box = new Rectangle2D.Double(Page.RIGHT - width, 100, width, Mock.LINK_H);
                card(box, Mock.LINK_RADIUS);
                spots.add(new PageSpot(box, PageSpot.ACCENT, text, Icons.EXTERNAL, () -> openLink(content.shopUrl)));
            }
            if (content.shop.isEmpty()) {
                notice(
                    Icons.SHOP,
                    "La boutique arrive bientôt",
                    "Grades, clés et avantages seront présentés ici.",
                    null,
                    null,
                    null);
                return;
            }
            double width = (Page.W - (Page.SHOP_COLUMNS - 1) * Page.GAP) / Page.SHOP_COLUMNS;
            double height = (Page.H - (Page.SHOP_ROWS - 1) * Page.GAP) / Page.SHOP_ROWS;
            for (int i = 0; i < content.shop.size(); i++) {
                ShopItem item = content.shop.get(i);
                Rectangle2D.Double box = new Rectangle2D.Double(
                    Page.X + i % Page.SHOP_COLUMNS * (width + Page.GAP),
                    Page.TOP + i / Page.SHOP_COLUMNS * (height + Page.GAP),
                    width,
                    height);
                // An item without a page of its own leads to the shop's front door.
                String url = item.url != null ? item.url : content.shopUrl;
                card(box, Page.RADIUS);
                pageInk.add(g2 -> paintShopItem(g2, item, box, url != null));
                if (url != null) {
                    spots.add(new PageSpot(box, PageSpot.CARD, null, null, () -> openLink(url)));
                }
            }
        }

        private void layoutDiscord() {
            pageInk.add(g2 -> paintHeader(g2, "COMMUNAUTÉ", "DISCORD"));
            PagesContent content = pagesContent;
            if (content == null) {
                layoutUnavailable(Icons.CHAT);
                return;
            }
            // One wide card for the server itself (icon, name, counters, a few words, Rejoindre) - as
            // tall as those words need - then a row of up to three smaller ones, down to the bottom of
            // the page, for what pages.json says goes on there.
            String words = content.discordText != null ? content.discordText
                : "Annonces, entraide, recrutement de factions et événements : tout se passe sur le Discord.";
            List<Label> text = wrap(words, bodyFont, 0, Math.min(Page.W - 2 * 26, 760), 4);
            Rectangle2D.Double box =
                new Rectangle2D.Double(Page.X, Page.TOP, Page.W, 26 + 72 + 20 + text.size() * 22.475 + 24);
            DiscordStats stats = discordStats;
            BufferedImage icon = stats == null ? null : remoteImages.get(stats.iconUrl);
            card(box, Page.RADIUS);
            pageInk.add(g2 -> paintDiscord(g2, content, stats, icon, text, box));
            if (content.discordUrl != null) {
                spots.add(
                    new PageSpot(
                        joinBox(box),
                        PageSpot.PRIMARY,
                        "Rejoindre le Discord",
                        Icons.EXTERNAL,
                        () -> openLink(content.discordUrl)));
            }
            double width = (Page.W - (Page.SHOP_COLUMNS - 1) * Page.GAP) / Page.SHOP_COLUMNS;
            double top = box.getMaxY() + Page.GAP;
            double height = Page.BOTTOM - top;
            // Icon, title and text sit as one block in the middle of each card's height - the same
            // block for all three (the tallest), so their icons line up.
            List<List<Label>> texts = new ArrayList<>();
            int rows = 0;
            for (Highlight highlight : content.highlights) {
                int fits = (int) ((height - 2 * 18 - 40 - 16 - 24) / 20.25);
                texts.add(wrap(highlight.text, cardTextFont, 0, width - 2 * 22, fits));
                rows = Math.max(rows, texts.get(texts.size() - 1)
                    .size());
            }
            double inset = (height - (40 + 16 + 24 + rows * 20.25 - 4)) / 2;
            for (int i = 0; i < content.highlights.size(); i++) {
                Highlight highlight = content.highlights.get(i);
                List<Label> lines = texts.get(i);
                Rectangle2D.Double below = new Rectangle2D.Double(Page.X + i * (width + Page.GAP), top, width, height);
                card(below, Page.RADIUS);
                pageInk.add(g2 -> paintHighlight(g2, highlight, lines, below, inset));
            }
        }

        /** The Rejoindre button: right side of the server's card, level with its icon. */
        private Rectangle2D.Double joinBox(Rectangle2D.Double card) {
            return new Rectangle2D.Double(card.getMaxX() - 26 - 262, card.y + 26 + 12, 262, 48);
        }

        /** No pages.json has been read (yet): say whether it's on its way or why it isn't coming. */
        private void layoutUnavailable(Shape icon) {
            if (pagesLoading || !pagesChecked) {
                notice(icon, "Chargement…", "Récupération des dernières informations du serveur.", null, null, null);
            } else {
                boolean file = pagesError != null && pagesError.startsWith(PAGES_FILE_ERROR);
                notice(
                    Icons.ALERT,
                    "Contenu indisponible",
                    file ? "Le contenu de cette page n'a pas pu être lu. Il sera de retour très vite."
                        : "Impossible de récupérer cette page pour le moment. Vérifie ta connexion, puis réessaie.",
                    pagesError,
                    "Réessayer",
                    () -> refreshPages(true));
            }
        }

        /** A page with nothing to list: one card with an icon, a line or two, and maybe a button. */
        private void notice(Shape icon, String title, String text, String detail, String buttonText, Runnable action) {
            double textX = Page.X + 26 + 44 + 18;
            double textWidth = Page.X + Page.MAIN_W - 26 - textX;
            List<Label> lines = wrap(text, bodyFont, 0, textWidth, 3);
            double height = 26 + 30 + lines.size() * 22.475 + (detail == null ? 0 : 24)
                + (buttonText == null ? 0 : 18 + Mock.LINK_H) + 24;
            Rectangle2D.Double box = mainBox(Math.max(height, 26 + 44 + 26));
            card(box, Page.RADIUS);
            pageInk.add(g2 -> {
                iconTile(g2, icon, Page.X + 26, box.y + 26, 44, 21);
                draw(g2, label(title, cardTitleFont, 0.17), textX, box.y + 26 + 17, INK);
                double baseline = box.y + 26 + 30 + 15.5;
                for (Label line : lines) {
                    draw(g2, line, textX, baseline, INK_DIM);
                    baseline += 22.475;
                }
                if (detail != null) {
                    draw(g2, clipped(detail, dateFont, 0.25, textWidth), textX, baseline + 2, INK_FAINT);
                }
            });
            if (buttonText != null) {
                double width = label(buttonText, linkFont, 0.27).width - 0.27 + 8 + 14 + 2 * Mock.LINK_PAD;
                spots.add(
                    new PageSpot(
                        new Rectangle2D.Double(textX, box.getMaxY() - 24 - Mock.LINK_H, width, Mock.LINK_H),
                        PageSpot.ACCENT,
                        buttonText,
                        Icons.REFRESH,
                        action));
            }
        }

        private void paintPage(Graphics2D g2) {
            for (java.util.function.Consumer<Graphics2D> ink : pageInk) {
                ink.accept(g2);
            }
        }

        /** A page's heading, on the dark left of the artwork: a small ember overline in the status
         *  row's wide-spaced capitals, and the page's name in the brand's Cinzel. */
        private void paintHeader(Graphics2D g2, String overline, String title) {
            draw(g2, label(overline, overlineFont, 2.07), Page.X, Page.OVERLINE_BASELINE, EMBER_BRIGHT);
            draw(g2, label(title, pageTitleFont, 1.56), Page.X, Page.TITLE_BASELINE, INK);
        }

        /** The ember-tinted square an icon sits in - the nav rail's active tile, reused as a motif. */
        private void iconTile(Graphics2D g2, Shape icon, double x, double y, double size, double iconSize) {
            double k = g2.getTransform()
                .getScaleX();
            Rectangle2D.Double tile = snapBox(x, y, size, size, k);
            g2.setColor(new Color(255, 90, 43, 36));
            g2.fill(rr(tile, size * 0.27));
            border(g2, tile, size * 0.27, hairline(k), new Color(255, 146, 66, 64));
            double inset = (size - iconSize) / 2;
            strokeIcon(g2, icon, x + inset, y + inset, iconSize, 2, EMBER_BRIGHT, true);
            if (icon == Icons.NEWS) {
                // (Feather's "rss" is two arcs and a dot - the dot is filled, like on the nav rail)
                AffineTransform mock = iconSpace(g2, x + inset, y + inset, iconSize);
                g2.fill(Icons.NEWS_DOT);
                g2.setTransform(mock);
            }
        }

        private double chipWidth(String text) {
            return label(text.toUpperCase(java.util.Locale.ROOT), chipFont, 1.1).width - 1.1 + 2 * 9;
        }

        /** A small capitals tag ("MISE À JOUR", "POPULAIRE"), 22px high, its top-left corner at (x, y). */
        private void chip(Graphics2D g2, String text, double x, double y) {
            double k = g2.getTransform()
                .getScaleX();
            Rectangle2D.Double box = snapBox(x, y, chipWidth(text), 22, k);
            g2.setColor(new Color(255, 90, 43, 41));
            g2.fill(rr(box, 6));
            border(g2, box, 6, hairline(k), new Color(255, 146, 66, 77));
            draw(g2, label(text.toUpperCase(java.util.Locale.ROOT), chipFont, 1.1), x + 9, y + 15, EMBER_BRIGHT);
        }

        private void paintNews(Graphics2D g2, NewsItem item, Rectangle2D.Double box, boolean featured,
            BufferedImage picture) {
            double pad = featured ? 24 : 20;
            double x = box.x + pad;
            double width = box.width - 2 * pad;
            double y = box.y + (featured ? 22 : 16);
            double bottom = box.getMaxY() - (featured ? 22 : 16);
            if (picture != null) {
                paintPicture(g2, picture, box);
                y += Page.PICTURE_H;
            }
            double afterTag = x;
            if (item.tag != null) {
                chip(g2, item.tag, x, y);
                afterTag += chipWidth(item.tag) + 10;
            }
            if (item.date != null) {
                Label date = clipped(frenchDate(item.date), dateFont, 0.25, x + width - afterTag);
                draw(g2, date, afterTag, y + 15.5, INK_FAINT);
            }
            if (item.tag != null || item.date != null) {
                y += 22 + (featured ? 14 : 10);
            }
            if (!featured) {
                // title on one line, then what fits of the text; an arrow in the corner if it leads
                // somewhere (the title makes room for it when there's no tag/date row above)
                boolean meta = item.tag != null || item.date != null;
                if (item.url != null) {
                    strokeIcon(g2, Icons.ARROW_RIGHT, box.getMaxX() - pad - 16, box.y + 19, 16, 2, INK_FAINT, true);
                }
                double titleWidth = width - (item.url != null && !meta ? 28 : 0);
                draw(g2, clipped(item.title, cardTitleFont, 0.17, titleWidth), x, y + 15, INK);
                y += 24;
                for (Label line : wrap(item.text, cardTextFont, 0, width, (int) ((bottom - y) / 20.25))) {
                    draw(g2, line, x, y + 14, INK_DIM);
                    y += 20.25;
                }
                return;
            }
            if (item.url != null) {
                Label more = label("Lire la suite", moreFont, 0.27);
                draw(g2, more, x, bottom - 4, EMBER_BRIGHT);
                strokeIcon(g2, Icons.ARROW_RIGHT, x + more.width + 6, bottom - 16.5, 15, 2.2, EMBER_BRIGHT, true);
                bottom -= 32;
            }
            for (Label line : wrap(item.title, headlineFont, 0.24, width, 2)) {
                draw(g2, line, x, y + 21, INK);
                y += 29;
            }
            y += 6;
            for (Label line : wrap(item.text, bodyFont, 0, width, (int) ((bottom - y + 0.5) / 22.475))) {
                draw(g2, line, x, y + 15.5, INK_DIM);
                y += 22.475;
            }
        }

        /** A news item's picture across the top of its card (object-fit: cover), fading into the card
         *  at the bottom so the tag under it reads the same on any picture. Left clear of the card's
         *  hairline border. */
        private void paintPicture(Graphics2D g2, BufferedImage picture, Rectangle2D.Double box) {
            double k = g2.getTransform()
                .getScaleX();
            double line = hairline(k);
            Rectangle2D.Double edge = snapBox(box.x, box.y, box.width, Page.PICTURE_H, k);
            Rectangle2D.Double frame =
                new Rectangle2D.Double(edge.x + line, edge.y + line, edge.width - 2 * line, edge.height - line);
            Area shape = new Area(rr(frame.x, frame.y, frame.width, frame.height + Page.RADIUS, Page.RADIUS - line));
            shape.intersect(new Area(frame));

            double cover = Math.max(frame.width / picture.getWidth(), frame.height / picture.getHeight());
            double drawW = picture.getWidth() * cover;
            double drawH = picture.getHeight() * cover;
            BufferedImage scaled = Fx.resize(
                picture,
                Math.max(1, (int) Math.round(drawW * k)),
                Math.max(1, (int) Math.round(drawH * k)));
            g2.setPaint(
                new TexturePaint(
                    scaled,
                    new Rectangle2D.Double(
                        frame.x + (frame.width - drawW) / 2,
                        frame.y + (frame.height - drawH) / 2,
                        drawW,
                        drawH)));
            g2.fill(shape);
            Color veil = new Color(17, 9, 8);
            g2.setPaint(
                cssGradient(
                    frame,
                    180,
                    new float[] {0F, 0.5F, 1F},
                    new Color[] {alpha(veil, 0), alpha(veil, 0), alpha(veil, 0.82)}));
            g2.fill(shape);
        }

        private void paintShopItem(Graphics2D g2, ShopItem item, Rectangle2D.Double box, boolean link) {
            double pad = 20;
            double x = box.x + pad;
            double width = box.width - 2 * pad;
            iconTile(g2, Icons.named(item.icon, Icons.SHOP), x, box.y + pad, 44, 21);
            if (item.tag != null) {
                chip(g2, item.tag, box.getMaxX() - pad - chipWidth(item.tag), box.y + pad + 11);
            }
            double y = box.y + pad + 44 + 16;
            draw(g2, clipped(item.name, shopNameFont, 0.19, width), x, y + 16, INK);
            y += 28;
            double bottom = box.getMaxY() - 22;
            for (Label line : wrap(item.text, cardTextFont, 0, width, (int) ((bottom - 26 - y) / 20.25))) {
                draw(g2, line, x, y + 14, INK_DIM);
                y += 20.25;
            }
            double right = box.getMaxX() - pad;
            if (link) {
                Label see = label("Voir", moreFont, 0.27);
                strokeIcon(g2, Icons.ARROW_RIGHT, right - 15, bottom - 12.5, 15, 2.2, INK_DIM, true);
                draw(g2, see, right - 15 - 6 - see.width, bottom, INK_DIM);
                right -= 15 + 6 + see.width + 12;
            }
            if (item.price != null) {
                draw(g2, clipped(item.price, priceFont, 0.2, right - x), x, bottom + 1, EMBER_BRIGHT);
            }
        }

        private void paintDiscord(Graphics2D g2, PagesContent content, DiscordStats stats, BufferedImage icon,
            List<Label> text, Rectangle2D.Double box) {
            double k = g2.getTransform()
                .getScaleX();
            double pad = 26;
            double x = box.x + pad;
            double y = box.y + pad;
            Rectangle2D.Double join = joinBox(box);

            // The server's own icon once Discord has sent it, the rail's chat glyph until then.
            if (icon == null) {
                iconTile(g2, Icons.CHAT, x, y, 72, 32);
            } else {
                Rectangle2D.Double tile = snapBox(x, y, 72, 72, k);
                BufferedImage scaled =
                    Fx.resize(icon, (int) Math.round(tile.width * k), (int) Math.round(tile.height * k));
                g2.setPaint(new TexturePaint(scaled, tile));
                g2.fill(rr(tile, 20));
                border(g2, tile, 20, hairline(k), new Color(255, 200, 150, 90));
            }

            double textX = x + 72 + 20;
            String name = stats != null && stats.name != null ? stats.name : "Discord FuryMc";
            draw(g2, clipped(name, headlineFont, 0.24, join.x - 24 - textX), textX, y + 31, INK);

            // The counters, written like the status row above Jouer: "● 128 EN LIGNE • 1 204 MEMBRES".
            double baseline = y + 59;
            if (stats != null && stats.online >= 0 && stats.members >= 0) {
                Rectangle2D.Double dot = snapBox(textX, baseline - 8.5, 8, 8, k);
                g2.setPaint(
                    new RadialGradientPaint(
                        new Point2D.Double(dot.getCenterX(), dot.getCenterY()),
                        11F,
                        new float[] {0F, 0.36F, 1F},
                        new Color[] {alpha(ONLINE_GREEN, 0.55), alpha(ONLINE_GREEN, 0.4), alpha(ONLINE_GREEN, 0)}));
                g2.fill(new Ellipse2D.Double(dot.getCenterX() - 11, dot.getCenterY() - 11, 22, 22));
                g2.setColor(ONLINE_GREEN);
                g2.fill(rr(dot, 4));
                double at = textX + 8 + Mock.STATUS_GAP;
                Label online = label(grouped(stats.online) + " EN LIGNE", statusStrongFont, 1.92);
                draw(g2, online, at, baseline, ONLINE_GREEN);
                at += online.width + Mock.STATUS_GAP;
                Label separator = label("•", statusSepFont, 0);
                draw(g2, separator, at, baseline - 0.5, INK_FAINT);
                at += separator.width + Mock.STATUS_GAP;
                String members = grouped(stats.members) + (stats.members == 1 ? " MEMBRE" : " MEMBRES");
                draw(g2, label(members, statusFont, 1.92), at, baseline, INK_DIM);
            } else {
                String waiting = content.discordUrl == null ? "BIENTÔT DISPONIBLE"
                    : discordLoading ? "CONNEXION À DISCORD..." : "SERVEUR COMMUNAUTAIRE";
                draw(g2, label(waiting, statusFont, 1.92), textX, baseline, INK_DIM);
            }

            y += 72 + 20;
            for (Label line : text) {
                draw(g2, line, x, y + 15.5, INK_DIM);
                y += 22.475;
            }

            // Under the Rejoindre button (a PageSpot, see layoutDiscord): where it leads. Without a link
            // in pages.json there is no button, only a line saying so.
            if (content.discordUrl == null) {
                Label soon = label("Lien d'invitation bientôt disponible", dateFont, 0.25);
                draw(g2, soon, box.getMaxX() - pad - soon.width, join.getCenterY() + 4.5, INK_FAINT);
            } else {
                String shown = content.discordUrl.replaceFirst("^https?://(www\\.)?", "");
                Label address = clipped(shown, dateFont, 0.25, join.width);
                draw(g2, address, join.getCenterX() - (address.width - 0.25) / 2, join.getMaxY() + 22, INK_FAINT);
            }
        }

        private void paintHighlight(Graphics2D g2, Highlight highlight, List<Label> text, Rectangle2D.Double box,
            double inset) {
            double pad = 22;
            double x = box.x + pad;
            double width = box.width - 2 * pad;
            double y = box.y + inset;
            iconTile(g2, Icons.named(highlight.icon, Icons.STAR), x, y, 40, 19);
            y += 40 + 16;
            draw(g2, clipped(highlight.title, cardTitleFont, 0.17, width), x, y + 14, INK);
            y += 24;
            for (Label line : text) {
                draw(g2, line, x, y + 14, INK_DIM);
                y += 20.25;
            }
        }

        /** {@code text} set in at most {@code maxLines} lines no wider than {@code maxWidth}: broken at
         *  spaces, greedily, with "\n" forcing a new line; when it doesn't all fit, the last line ends
         *  with an ellipsis. */
        private List<Label> wrap(String text, Font font, double letterSpacing, double maxWidth, int maxLines) {
            List<Label> lines = new ArrayList<>();
            if (text == null || maxLines <= 0) {
                return lines;
            }
            List<String> rows = new ArrayList<>();
            for (String paragraph : text.split("\n")) {
                String row = "";
                for (String word : paragraph.trim()
                    .split("\\s+")) {
                    String longer = row.isEmpty() ? word : row + " " + word;
                    if (!row.isEmpty() && advance(longer, font, letterSpacing) > maxWidth) {
                        rows.add(row);
                        row = word;
                    } else {
                        row = longer;
                    }
                }
                rows.add(row);
            }
            for (int i = 0; i < rows.size() && i < maxLines; i++) {
                boolean more = i == maxLines - 1 && rows.size() > maxLines;
                lines.add(clipped(rows.get(i), font, letterSpacing, maxWidth, more));
            }
            return lines;
        }

        /** One line of text, cut with an ellipsis if it's wider than {@code maxWidth}. */
        private Label clipped(String text, Font font, double letterSpacing, double maxWidth) {
            return clipped(text, font, letterSpacing, maxWidth, false);
        }

        /** {@code more}: the text goes on after this line, which therefore ends with an ellipsis even
         *  if it fits. */
        private Label clipped(String text, Font font, double letterSpacing, double maxWidth, boolean more) {
            if (!more && advance(text, font, letterSpacing) <= maxWidth) {
                return label(text, font, letterSpacing);
            }
            String cut = text;
            while (cut.length() > 1 && advance(ellipsized(cut), font, letterSpacing) > maxWidth) {
                cut = cut.substring(0, cut.length() - 1);
            }
            return label(ellipsized(cut), font, letterSpacing);
        }

        private String ellipsized(String cut) {
            return cut.replaceAll("[\\s.,;:!?…-]+$", "") + "…";
        }
    }

    /** The pseudo inside the profile pill: the signed-in account's (see MainCard#sessionChanged). It is
     *  painted like every other label of the screen (same outlines, same sub-pixel spacing), so the pill
     *  is the mockup's to the pixel; MainCard sizes the pill around it. */
    private final class PseudoField extends JTextField {

        PseudoField(String text) {
            super(text);
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (isFocusOwner()) {
                super.paintComponent(g);
                return;
            }
            Graphics2D g2 = mainCard.mockGraphics(g, this);
            draw(g2, mainCard.pseudoLabel(), mainCard.pillX + Mock.NAME_X, Mock.PILL_Y + Mock.NAME_BASELINE, INK);
            g2.dispose();
        }
    }

    /** Flat window glyph (minimize / close), exactly the mockup's: no button chrome at all, 68% opaque
     *  until hovered. */
    private final class WindowControlButton extends JButton {

        private final boolean isClose;
        private boolean hovered;

        WindowControlButton(boolean isClose) {
            this.isClose = isClose;
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {

                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = mainCard.mockGraphics(g, this);
            // .winctl .icon-btn { opacity: .68 } :hover { opacity: 1 }
            Color color = alpha(INK, hovered ? 1 : 0.68);
            if (isClose) {
                strokeIcon(g2, Icons.CLOSE, Mock.CLOSE_X, Mock.ICON_Y, Mock.ICON, 2.2, color, false);
            } else {
                strokeIcon(g2, Icons.MINIMIZE, Mock.MINIMIZE_X, Mock.ICON_Y, Mock.ICON, 2.4, color, false);
            }
            g2.dispose();
        }
    }

    /** Hotspot over the decorative bell in the top bar (tooltip + hover) - purely cosmetic since there's
     *  no real notification feed. The bell is painted by MainCard: the glow of its "notif-dot" reaches
     *  further than a component this size could paint. */
    private final class BellIcon extends JComponent {

        private boolean hovered;

        BellIcon() {
            setOpaque(false);
            addMouseListener(new MouseAdapter() {

                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    mainCard.refresh();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    mainCard.refresh();
                }
            });
        }
    }

    /** The glyph at the end of the profile pill - the mockup's "logout" icon, drawn as-is. Clicking it
     *  signs the player out (see {@link #signOut}) and brings the sign-in card back. */
    private final class EditPseudoIcon extends JComponent {

        private boolean hovered;

        EditPseudoIcon() {
            setOpaque(false);
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {

                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = mainCard.mockGraphics(g, this);
            // .profile-pill svg.logout { width: 13px; height: 13px; opacity: .55; margin-left: 2px }
            strokeIcon(
                g2,
                Icons.LOGOUT,
                mainCard.pillX + mainCard.pillW - 28,
                Mock.PILL_Y + 13.5,
                13,
                2,
                alpha(INK, hovered ? 1 : 0.55),
                false);
            g2.dispose();
        }
    }

    /** One nav-rail icon - the mockup's own glyph, in the muted ink color (ember for the one whose
     *  screen is showing). The active tile's background and glowing side bar are painted by MainCard,
     *  under this; what a click does is wired in MainCard's constructor. */
    private final class NavIconButton extends JButton {

        private final NavGlyph glyph;
        private final int slot;
        private boolean hovered;

        NavIconButton(NavGlyph glyph, int slot, String tooltip) {
            this.glyph = glyph;
            this.slot = slot;
            setToolTipText(tooltip);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {

                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = mainCard.mockGraphics(g, this);
            // (Paramètres, the last slot, opens a dialog: it is never "the current screen")
            boolean active = slot == mainCard.view.ordinal();
            double x = Mock.NAV_X;
            double y = Mock.NAV_Y[slot];
            if (hovered && !active) {
                // Not in the mockup, which has no hover states: a faint tile, so the rail answers the mouse.
                double k = g2.getTransform()
                    .getScaleX();
                g2.setColor(new Color(255, 255, 255, 15));
                g2.fill(rr(snapBox(x, y, Mock.NAV, Mock.NAV, k), 11));
            }
            // .nav-item { color: text-muted } .nav-item.active { color: ember-bright } svg { stroke-width: 2 }
            Color color = active ? EMBER_BRIGHT : hovered ? INK : INK_DIM;
            double inset = (Mock.NAV - Mock.NAV_ICON) / 2;
            strokeIcon(g2, Icons.of(glyph), x + inset, y + inset, Mock.NAV_ICON, 2, color, true);
            if (glyph == NavGlyph.NEWS) {
                iconSpace(g2, x + inset, y + inset, Mock.NAV_ICON);
                g2.fill(Icons.NEWS_DOT);
            }
            g2.dispose();
        }
    }

    /** One of the three link pills under the logo (Discord / Site Web / Boutique): its label, and the
     *  way it answers the mouse. The frosted pill itself is one of MainCard's glass sprites, under this.
     *  The mockup shows all three at rest - Boutique singled out in ember - and, being a still, no hover
     *  state: that part is this launcher's own, in the mockup's vocabulary. A hovered pill brightens,
     *  its border sharpens and a soft glow spreads around it (painted by MainCard, it reaches past this
     *  component's rectangle). A click follows the link - see MainCard#followLink. */
    private final class LinkPill extends JComponent {

        private final String text;
        private final boolean accent;
        private final int slot;
        private final HoverFade hover = new HoverFade(this::hoverChanged);
        private boolean pressed;

        LinkPill(String text, boolean accent, int slot) {
            this.text = text;
            this.accent = accent;
            this.slot = slot;
            setOpaque(false);
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            // (registers the pill for tooltips; whether it has one is worked out by getToolTipText below)
            setToolTipText(text);
            addMouseListener(new MouseAdapter() {

                @Override
                public void mouseEntered(MouseEvent e) {
                    hover.set(true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    pressed = false;
                    hover.set(false);
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    pressed = SwingUtilities.isLeftMouseButton(e);
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    boolean click = pressed && contains(e.getPoint());
                    pressed = false;
                    repaint();
                    if (click) {
                        mainCard.followLink(LinkPill.this.slot);
                    }
                }
            });
        }

        /** Back to the unlit, unpressed state at once. */
        void rest() {
            pressed = false;
            hover.reset();
        }

        private void hoverChanged() {
            Rectangle2D.Double box = mainCard.linkBoxes[slot];
            mainCard.repaint(mainCard.area(box.x - 30, box.y - 30, box.width + 60, box.height + 60));
        }

        /** Only the pill a click can't do anything with has something to add to its label: Site Web
         *  while pages.json gives no address for it (the other two fall back on their page). */
        @Override
        public String getToolTipText(MouseEvent event) {
            return slot == 1 && mainCard.linkUrl(slot) == null ? text + " (bientôt disponible)" : null;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = mainCard.mockGraphics(g, this);
            g2.setComposite(AlphaComposite.SrcOver.derive(mainCard.viewFade));
            Rectangle2D.Double box = mainCard.linkBoxes[slot];
            float lit = hover.value();
            if (lit > 0 || pressed) {
                double k = g2.getTransform()
                    .getScaleX();
                Rectangle2D.Double edge = snapBox(box.x, box.y, box.width, box.height, k);
                g2.setColor(pressed ? new Color(0, 0, 0, 44) : new Color(255, 255, 255, Math.round(20 * lit)));
                g2.fill(rr(edge, Mock.LINK_RADIUS));
                border(
                    g2,
                    edge,
                    Mock.LINK_RADIUS,
                    hairline(k),
                    accent ? alpha(EMBER_BRIGHT, 0.5 * lit) : new Color(255, 255, 255, Math.round(50 * lit)));
            }
            // .link-btn { font: 600 13.5px Rajdhani; letter-spacing: .02em }
            draw(
                g2,
                label(text, mainCard.linkFont, 0.27),
                box.x + Mock.LINK_PAD,
                box.y + Mock.LINK_BASELINE,
                accent ? mix(EMBER_BRIGHT, new Color(0xFF, 0xC4, 0x9E), lit) : mix(INK, Color.WHITE, lit));
            g2.dispose();
        }
    }

    /** Invisible hotspot over the logo. The logo itself is painted by MainCard (it has to sit under
     *  the link pills and their frosted glass, like in the mockup) - this only eases its zoom in and out
     *  while the mouse is over it ("fondu" rather than an instant snap, as before). The zoom is gentler
     *  than it used to be: the mockup's layout leaves the logo much less room to grow into. */
    private final class HoverLogo extends JComponent {

        private static final float MAX_SCALE = 1.06F;
        private static final float SCALE_STEP = 0.0075F;
        private static final int TICK_MS = 15;

        private float targetScale = 1F;
        private Timer animTimer;

        HoverLogo() {
            setOpaque(false);
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {

                @Override
                public void mouseEntered(MouseEvent e) {
                    animateTo(MAX_SCALE);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    animateTo(1F);
                }
            });
        }

        private void animateTo(float target) {
            targetScale = target;
            if (animTimer != null && animTimer.isRunning()) {
                return;
            }
            animTimer = new Timer(TICK_MS, null);
            animTimer.addActionListener(e -> {
                float scale = mainCard.logoZoom;
                if (Math.abs(scale - targetScale) <= SCALE_STEP) {
                    scale = targetScale;
                    ((Timer) e.getSource()).stop();
                } else {
                    scale += scale < targetScale ? SCALE_STEP : -SCALE_STEP;
                }
                mainCard.logoZoom = scale;
                mainCard.repaint();
            });
            animTimer.start();
        }
    }

    /** The Jouer button, fused with the download/update progress bar exactly like the mockup's
     *  .play-btn: a dark base, an ember "fill" whose width tracks the download percent, a sheen sweeping
     *  across that fill, a download glyph + label on the left and the percent on the right. The mockup
     *  only shows that in-progress state; at rest the fill simply covers the whole button, with a play
     *  glyph + "JOUER" centered on it (see setDownloading/setProgress, called from onPlay()). Its drop
     *  shadow is painted by MainCard, underneath.
     *
     *  <p>
     *  The sheen makes this the one component that repaints many times a second, so everything else is
     *  rendered once per state into sprites and only blitted from then on. */
    private final class PlayButton extends JButton {

        private final Font labelFont = Fonts.RAJDHANI_700.deriveFont(15F);
        private final Font percentFont = Fonts.RAJDHANI_600.deriveFont(14F);
        private final Font idleFont = Fonts.RAJDHANI_700.deriveFont(16F);

        private boolean hovered;
        private boolean pressed;
        private boolean downloading;
        private int percent;
        private String busyLabel = BUSY_UPDATING;

        // The button in its current state, as layers (face == null: to redo). Back to front:
        private Sprite face; // base, fill, border
        private Sprite sheenLayer; // the sheen - the one picture redone at every frame
        private Sprite content; // glyph, label, percent
        private Sprite fillMask; // the shape of the fill, which the sheen is cut out with
        private double faceDensity;
        private boolean sheenOnScreen;

        PlayButton() {
            super("JOUER");
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {

                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    stateChanged();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    pressed = false;
                    stateChanged();
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    pressed = true;
                    stateChanged();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    pressed = false;
                    stateChanged();
                }
            });
        }

        private void stateChanged() {
            face = null;
            repaint();
        }

        void setDownloading(boolean downloading) {
            this.downloading = downloading;
            if (!downloading) {
                percent = 0;
            }
            setCursor(
                java.awt.Cursor.getPredefinedCursor(
                    downloading ? java.awt.Cursor.DEFAULT_CURSOR : java.awt.Cursor.HAND_CURSOR));
            stateChanged();
        }

        void setProgress(int percent) {
            this.percent = Math.max(0, Math.min(100, percent));
            stateChanged();
        }

        /** What the button says next to the download glyph while it's busy - "Mise à jour en cours" in
         *  the mockup, which is only true while something is actually being downloaded. */
        void setBusyLabel(String busyLabel) {
            this.busyLabel = busyLabel;
            stateChanged();
        }

        /** One animation frame (see MainCard#tick): repaint while the sheen is crossing the fill, and
         *  once more after it has left. Deliberately tracked here rather than in paintComponent: an ember
         *  drifting past repaints a corner of the button, which says nothing about the rest of it. */
        void animate() {
            boolean crossing = sheen(null, faceDensity);
            if (crossing || sheenOnScreen) {
                repaint();
            }
            sheenOnScreen = crossing;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = mainCard.mockGraphics(g, this);
            double k = g2.getTransform()
                .getScaleX();
            if (face == null || k != faceDensity) {
                faceDensity = k;
                face = mainCard.render(k, Mock.BAR_X, Mock.PLAY_Y, Mock.PLAY_W, Mock.PLAY_H, this::paintFace);
                content = mainCard.render(k, Mock.BAR_X, Mock.PLAY_Y, Mock.PLAY_W, Mock.PLAY_H, this::paintContent);
                fillMask = mainCard.render(k, Mock.BAR_X, Mock.PLAY_Y, Mock.PLAY_W, Mock.PLAY_H, mask -> {
                    mask.setColor(Color.WHITE);
                    mask.fill(fillShape(k));
                });
                int w = face.image.getWidth();
                int h = face.image.getHeight();
                if (sheenLayer == null || sheenLayer.image.getWidth() != w || sheenLayer.image.getHeight() != h
                    || sheenLayer.x != face.x || sheenLayer.y != face.y) {
                    sheenLayer = new Sprite(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE), face.x, face.y);
                }
            }
            mainCard.blit(g2, face, 1F);
            if (mainCard.motion) {
                sheen(g2, k);
            }
            mainCard.blit(g2, content, 1F);
            g2.dispose();
        }

        /** .play-btn's box, edges on the pixel grid. */
        private Rectangle2D.Double box(double k) {
            return snapBox(Mock.BAR_X, Mock.PLAY_Y, Mock.PLAY_W, Mock.PLAY_H, k);
        }

        /** What is inside the button's 1px border - where its overflow: hidden clips the fill to. */
        private Rectangle2D.Double inner(double k) {
            Rectangle2D.Double box = box(k);
            double line = hairline(k);
            return new Rectangle2D.Double(box.x + line, box.y + line, box.width - 2 * line, box.height - 2 * line);
        }

        /** .play-fill { inset: 0; width: 46% } - the whole inside at rest, the done part while busy. */
        private Rectangle2D.Double fillBox(double k) {
            Rectangle2D.Double inner = inner(k);
            double width = downloading ? snap(inner.width * percent / 100.0, k) : inner.width;
            return new Rectangle2D.Double(inner.x, inner.y, width, inner.height);
        }

        /** The fill as it shows: its box, less the button's rounded corners. */
        private Area fillShape(double k) {
            Area fill = new Area(fillBox(k));
            fill.intersect(new Area(rr(inner(k), Mock.PLAY_RADIUS - hairline(k))));
            return fill;
        }

        private void paintFace(Graphics2D g2) {
            double k = g2.getTransform()
                .getScaleX();
            double line = hairline(k);
            boolean idle = !downloading;

            // .play-btn { background: linear-gradient(180deg, #2a110c, #1a0908); border-radius: 10px }
            Rectangle2D.Double box = box(k);
            g2.setPaint(
                cssGradient(
                    box,
                    180,
                    new float[] {0F, 1F},
                    new Color[] {new Color(0x2A, 0x11, 0x0C), new Color(0x1A, 0x09, 0x08)}));
            g2.fill(rr(box, Mock.PLAY_RADIUS));

            // .play-fill { background: linear-gradient(90deg, ember-deep, ember 70%, ember-bright) }
            Rectangle2D.Double inner = inner(k);
            Area inside = new Area(rr(inner, Mock.PLAY_RADIUS - line));
            Rectangle2D.Double fillBox = fillBox(k);
            if (fillBox.width > 0) {
                Area fill = fillShape(k);
                g2.setPaint(
                    cssGradient(
                        fillBox,
                        90,
                        new float[] {0F, 0.7F, 1F},
                        new Color[] {EMBER_DEEP, EMBER, EMBER_BRIGHT}));
                g2.fill(fill);
                if (idle && (hovered || pressed)) {
                    // Not in the mockup, which has no hover states: Jouer lights up / sinks a little.
                    g2.setColor(pressed ? new Color(0, 0, 0, 28) : new Color(255, 255, 255, 22));
                    g2.fill(fill);
                }
            }
            if (!idle && fillBox.width < inner.width - line / 2) {
                paintFillGlow(g2, inside, fillBox, inner.getMaxX());
            }

            // .play-btn { border: 1px solid rgba(255,148,82,.3) }
            border(g2, box, Mock.PLAY_RADIUS, line, new Color(255, 148, 82, idle && hovered ? 150 : 77));
        }

        /** .play-content, which sits above the fill and its sheen. */
        private void paintContent(Graphics2D g2) {
            double x = Mock.BAR_X;
            double y = Mock.PLAY_Y;
            double w = Mock.PLAY_W;
            double h = Mock.PLAY_H;
            if (!downloading) {
                // Not in the mockup (it only shows a download in progress): play glyph + label, centered.
                Label label = label(getText(), idleFont, 2.2);
                double labelWidth = label.width - 2.2;
                double left = x + (w - (16 + 10 + labelWidth)) / 2;
                AffineTransform mock = iconSpace(g2, left, y + h / 2 - 8, 16);
                g2.setColor(Color.WHITE);
                g2.setStroke(new BasicStroke(2.4F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.fill(Icons.PLAY);
                g2.draw(Icons.PLAY);
                g2.setTransform(mock);
                draw(g2, label, left + 16 + 10, y + 31.2, Color.WHITE);
            } else {
                // .play-content { padding: 0 16px; gap: 10px } svg 18px, .play-label { 700 15px;
                // letter-spacing: .02em }, .play-sub { margin-left: auto; 600 14px; rgba(255,255,255,.92) }
                strokeIcon(g2, Icons.DOWNLOAD, x + 17, y + 17, 18, 2.2, Color.WHITE, true);
                draw(g2, label(busyLabel, labelFont, 0.3), x + 45, y + 30.5, INK);
                Label percentLabel = label(percent + "%", percentFont, 0);
                draw(g2, percentLabel, x + w - 17 - percentLabel.width, y + 30, new Color(255, 255, 255, 235));
            }
        }

        /** .play-fill { box-shadow: 0 0 26px 2px rgba(255,120,60,.55) }: what of the fill's glow the
         *  button's overflow: hidden lets through - a soft ember halo spilling past the fill's right edge
         *  into the dark part of the bar. The shadow of a rectangle is separable, so it's computed
         *  directly rather than by blurring anything. */
        private void paintFillGlow(Graphics2D g2, Area inside, Rectangle2D.Double fillBox, double right) {
            double k = g2.getTransform()
                .getScaleX();
            double sigma = 13;
            double from = fillBox.getMaxX();
            double to = Math.min(right, from + 2 + 3 * sigma);
            int w = Math.max(1, (int) Math.ceil((to - from) * k));
            int h = Math.max(1, (int) Math.ceil(fillBox.height * k));
            BufferedImage glow = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            int[] pixels = Fx.pixels(glow);
            for (int py = 0; py < h; py++) {
                double across = Fx.coverage(fillBox.y + (py + 0.5) / k, fillBox.y - 2, fillBox.getMaxY() + 2, sigma);
                for (int px = 0; px < w; px++) {
                    double along = Fx.coverage(from + (px + 0.5) / k, fillBox.x - 2, from + 2, sigma);
                    int glowAlpha = (int) Math.round(255 * 0.55 * along * across);
                    pixels[py * w + px] = glowAlpha << 24 | 255 << 16 | 120 << 8 | 60;
                }
            }
            Area area = new Area(new Rectangle2D.Double(from, fillBox.y, to - from, fillBox.height));
            area.intersect(inside);
            g2.setPaint(new TexturePaint(glow, new Rectangle2D.Double(from, fillBox.y, w / k, h / k)));
            g2.fill(area);
        }

        /** .play-fill::after { background: linear-gradient(120deg, transparent 30%, rgba(255,255,255,.18) 48%,
         *  transparent 66%); background-size: 220% 100%; animation: sheen 2.6s linear infinite } - a soft
         *  diagonal band of light crossing the fill, background-position going from 160% to -60%.
         *  Draws it on {@code g2} - or, with no g2, only works out whether there is anything to draw right
         *  now (the band spends part of each cycle off the fill).
         *
         *  <p>
         *  The band is put together in its own little picture and cut out with the fill's mask, rather
         *  than drawn through g2.clip(shape): plain rectangle fills and blits, which is all that should
         *  run 30 times a second, and smooth round corners where a clip would leave jagged ones. */
        private boolean sheen(Graphics2D g2, double k) {
            if (k <= 0) {
                return true;
            }
            Rectangle2D.Double fill = fillBox(k);
            if (fill.width <= 0) {
                return false;
            }
            double phase = mainCard.frameTime / 2.6 % 1;
            double tileWidth = 2.2 * fill.width;
            double offset = (fill.width - tileWidth) * (1.6 - 2.2 * phase);
            Graphics2D layer = null;
            for (int i = -1; i <= 1; i++) {
                Rectangle2D.Double tile =
                    new Rectangle2D.Double(fill.x + offset + i * tileWidth, fill.y, tileWidth, fill.height);
                // The band is the 30%..66% stretch of the tile's gradient line, which runs at 120deg:
                // across the fill's height that covers these x.
                double line = 0.866 * tile.width + 0.5 * tile.height;
                double from = tile.getCenterX() - (0.20 * line + 0.25 * tile.height) / 0.866;
                double to = tile.getCenterX() + (0.16 * line + 0.25 * tile.height) / 0.866;
                if (to <= fill.x || from >= fill.getMaxX()) {
                    continue;
                }
                if (g2 == null) {
                    return true;
                }
                if (layer == null) {
                    layer = sheenLayer.image.createGraphics();
                    layer.setComposite(AlphaComposite.Clear);
                    layer.fillRect(0, 0, sheenLayer.image.getWidth(), sheenLayer.image.getHeight());
                    layer.setComposite(AlphaComposite.SrcOver);
                    layer.translate(-sheenLayer.x, -sheenLayer.y);
                    layer.scale(k, k);
                }
                Color clear = new Color(255, 255, 255, 0);
                layer.setPaint(
                    cssGradient(
                        tile,
                        120,
                        new float[] {0F, 0.30F, 0.48F, 0.66F, 1F},
                        new Color[] {clear, clear, new Color(255, 255, 255, 46), clear, clear}));
                layer.fill(fill);
            }
            if (layer == null) {
                return false;
            }
            layer.setTransform(new AffineTransform());
            layer.setComposite(AlphaComposite.DstIn);
            layer.drawImage(fillMask.image, 0, 0, null);
            layer.dispose();
            mainCard.blit(g2, sheenLayer, 1F);
            return true;
        }
    }

    // ---- pages (Actualités / Boutique / Discord) ---------------------------------------------------

    // =============================================================================================
    //  Sign-in with the website account - the "Connexion au compte du site" mockup
    // =============================================================================================

    /** Measurements of the sign-in card of the "Launcher FuryMc - Connexion au compte du site" mockup, in
     *  its CSS pixels, read from the browser's own layout of it (see the pack's outils/mesurer.py). The
     *  card is a column: everything below is an offset from its top-left corner, and its height follows
     *  from what it holds (see {@link LoginOverlay#arrange}). */
    private static final class LoginMock {

        static final double W = 372; // form { width: 372px }
        static final double X = Mock.IN_X + Mock.IN_W / 2 - W / 2; // left: 50%; transform: translate(-50%, ...)
        static final double CENTER_Y = Mock.IN_Y + 0.53 * Mock.IN_H; // top: 53%
        static final double RADIUS = 14;
        static final double LEFT = 29; // border 1px + padding 28px
        static final double INNER = 314;
        static final double TOP = 27; // border 1px + padding 26px
        static final double BOTTOM = 23; // padding 22px + border 1px
        static final double GAP = 14; // form { gap: 14px }

        // head: the 34px mark, then the title over its one line of explanation
        static final double MARK_Y = 2.687;
        static final double MARK = 34;
        static final double TITLE_X = 75; // 29 + 34 + gap 12
        static final double TITLE_BASELINE = 16;
        static final double SUB_BASELINE = 33.843;
        static final double HEAD = 39.391 + 2 + GAP; // to the top of what comes next

        // the red line under the head, when something went wrong
        static final double ALERT_H = 36.875;
        static final double ALERT_ICON_X = 42;
        static final double ALERT_ICON_Y = 10.437;
        static final double ALERT_TEXT_X = 67;
        static final double ALERT_BASELINE = 22;

        // a labelled field: the label's 15px line, 6px, the 42px box
        static final double LABEL_BASELINE = 11;
        static final double FIELD_Y = 21;
        static final double FIELD_H = 42;
        static final double FIELD_TEXT_X = 45; // 29 + border 1 + padding 13 + the input's own 2px
        static final double NAME_ROOM = 282; // how wide the pseudo can be typed before it scrolls
        static final double SECRET_ROOM = 260; // the password: the eye takes the rest
        static final double FIELD_BASELINE = 25.493;
        static final double FIELD_STEP = FIELD_Y + FIELD_H + GAP;
        static final double EYE_X = 313;
        static final double EYE_Y = 12.5;
        static final double EYE = 17;

        // "Rester connecté" ... "Mot de passe oublié ?"
        static final double ROW_H = 18;
        static final double ROW_BASELINE = 13;
        static final double CHECK = 16;
        static final double CHECK_TEXT_X = 53; // 29 + 16 + gap 8

        // the wide button (margin-top: 2px), and the centered line under it
        static final double BUTTON_Y = 2;
        static final double BUTTON_H = 46;
        static final double BUTTON_BASELINE = 27.5; // its 19px line centered in the 44px inside
        static final double BUTTON_RADIUS = 10;
        static final double FOOT_BASELINE = 13;
        static final double FOOT_H = 18;

        // the six boxes of the two-factor code: 50px tall in a 52px row, 8px apart
        static final double CODE_Y = 22;
        static final double CODE_H = 50;
        static final double CODE_W = (INNER - 2 - 5 * 8) / 6;
        static final double CODE_PITCH = CODE_W + 8;
        static final double CODE_BASELINE = 31.5; // Cinzel's 27px line centered in the 48px inside
        static final double CODE_STEP = FIELD_Y + 52 + GAP;
        static final double BACK_H = 26;
        static final double BACK_BASELINE = 17;

        private LoginMock() {}
    }

    /** Like {@link #label}, with the typeface's own pair kerning applied - what a browser does, and what
     *  the two Cinzel titles of the sign-in card need to come out as wide as in the mockup. */
    private static Label kernedLabel(String text, Font font, double letterSpacing) {
        String key = "kerned/" + font.getFontName() + '/' + font.getSize2D() + '/' + letterSpacing + '/' + text;
        Label label = LABELS.get(key);
        if (label == null) {
            Map<java.awt.font.TextAttribute, Object> kerning = new HashMap<>();
            kerning.put(java.awt.font.TextAttribute.KERNING, java.awt.font.TextAttribute.KERNING_ON);
            char[] chars = text.toCharArray();
            GlyphVector glyphs = font.deriveFont(kerning)
                .layoutGlyphVector(LABEL_CONTEXT, chars, 0, chars.length, Font.LAYOUT_LEFT_TO_RIGHT);
            int count = glyphs.getNumGlyphs();
            for (int i = 1; i <= count; i++) {
                Point2D position = glyphs.getGlyphPosition(i);
                glyphs.setGlyphPosition(i, new Point2D.Double(position.getX() + i * letterSpacing, position.getY()));
            }
            label = new Label(glyphs.getOutline(), glyphs.getGlyphPosition(count).getX());
            LABELS.put(key, label);
        }
        return label;
    }

    /** The sign-in window: a dark veil over the whole main screen with the mockup's card in its middle,
     *  shown for as long as nobody is signed in - the launcher can't be used without an account of the
     *  website. It lives in the frame's layered pane, above the main card, and takes every click meant
     *  for what is under it; the brand and the three window glyphs of the top bar are painted again over
     *  the veil, and minimize / close still answer, like in the mockup.
     *
     *  <p>
     *  Two steps: pseudo (or e-mail) + password, then - only for an account that has two-factor
     *  authentication on - the 6-digit code. The network calls are {@link SiteAuth}'s, made off the
     *  event thread; the password is held just long enough to make them. */
    private final class LoginOverlay extends JComponent {

        private final Font titleFont = Fonts.CINZEL_800.deriveFont(19F);
        private final Font subFont = Fonts.RAJDHANI_500.deriveFont(13.5F);
        private final Font subStrongFont = Fonts.RAJDHANI_600.deriveFont(13.5F);
        private final Font labelFont = Fonts.RAJDHANI_600.deriveFont(11.5F);
        private final Font fieldFont = Fonts.RAJDHANI_600.deriveFont(15F);
        private final Font buttonFont = Fonts.RAJDHANI_700.deriveFont(15.5F);
        private final Font digitFont = Fonts.CINZEL_800.deriveFont(20F);

        private final Color placeholder = new Color(0xA8, 0x8A, 0x7D);
        private final Color alertInk = new Color(0xFF, 0xB3, 0xAA);

        private final LoginField nameField = new LoginField("Ton pseudo ou ton e-mail");
        private final SecretField passField = new SecretField("Ton mot de passe");
        private final CodeField codeField = new CodeField();
        private final Hot eye = new Hot("Afficher ou masquer le mot de passe", true, this::toggleSecret);
        private final Hot keepBox = new Hot(null, true, this::toggleKeep);
        private final Hot forgot = new Hot(null, true, () -> browse("/user/password/reset"));
        private final Hot submit = new Hot(null, true, this::submit);
        private final Hot create = new Hot(null, true, () -> browse("/user/register"));
        private final Hot back = new Hot(null, true, this::backToCredentials);
        private final Hot minimize = new Hot(null, false, () -> FuryMcLauncher.this.setState(JFrame.ICONIFIED));
        private final Hot close = new Hot(
            null,
            false,
            () -> FuryMcLauncher.this.dispatchEvent(new WindowEvent(FuryMcLauncher.this, WindowEvent.WINDOW_CLOSING)));

        // What the card is showing.
        private boolean codeStep;
        private boolean busy;
        private boolean keep = true;
        private boolean secretShown;
        private String error = "";
        // Held between the two steps only: the code goes to the site together with them.
        private String pendingLogin;
        private char[] pendingPassword;

        // Results of arrange(), in mockup px.
        private double cardTop;
        private double cardH;
        private double alertY;
        private double nameY;
        private double passY;
        private double rowY;
        private double codeY;
        private double buttonY;
        private double footY;

        // Pre-rendered pictures (see MainCard.Sprite): the card's three shadows, then everything the
        // card and the top bar show that isn't moving.
        private Sprite[] shadows;
        private String shadowsKey;
        private Sprite ink;
        private Sprite bar;
        private String inkKey;
        private double layersDensity;

        // Set while this code, not the player, changes a field's text.
        private boolean filling;

        private float appear = 1F;
        private Timer appearTimer;
        private final Timer spinner = new Timer(33, e -> repaintButton());
        private long spinnerStart;

        LoginOverlay() {
            setLayout(null);
            setOpaque(false);
            // (takes the keyboard itself while the site is being asked, see setBusy)
            setFocusable(true);
            // Tab goes round the card and never down to the screen under the veil.
            setFocusCycleRoot(true);
            add(nameField);
            add(passField);
            add(codeField);
            for (Hot hot : new Hot[] {eye, keepBox, forgot, submit, create, back, minimize, close}) {
                add(hot);
            }
            nameField.addActionListener(e -> {
                if (passField.getPassword().length == 0) {
                    passField.requestFocusInWindow();
                } else {
                    submit();
                }
            });
            passField.addActionListener(e -> submit());

            // The veil is as good a place to drag the window by as the background it covers. A click
            // on it lands nowhere else: the main screen stays out of reach until someone is signed in.
            Point[] dragOrigin = new Point[1];
            addMouseListener(new MouseAdapter() {

                @Override
                public void mousePressed(MouseEvent e) {
                    dragOrigin[0] = e.getPoint();
                }
            });
            addMouseMotionListener(new MouseMotionAdapter() {

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (dragOrigin[0] != null) {
                        Point at = FuryMcLauncher.this.getLocation();
                        FuryMcLauncher.this
                            .setLocation(at.x + e.getX() - dragOrigin[0].x, at.y + e.getY() - dragOrigin[0].y);
                    }
                }
            });
        }

        /** Brings the card up on its first step, with {@code notice} (may be empty) on its red line and
         *  the last pseudo used already typed in. */
        void open(String notice) {
            codeStep = false;
            busy = false;
            error = notice == null ? "" : notice;
            keep = config.getKeepSession();
            secretShown = false;
            forgetPending();
            fill(nameField, config.getUsername());
            fill(passField, "");
            codeField.clear();
            setBounds(0, 0, getParent().getWidth(), getParent().getHeight());
            setVisible(true);
            stepChanged();
            fadeIn();
        }

        void dismiss() {
            spinner.stop();
            forgetPending();
            fill(passField, "");
            codeField.clear();
            setVisible(false);
        }

        private void fill(JTextField field, String text) {
            filling = true;
            try {
                field.setText(text);
            } finally {
                filling = false;
            }
        }

        private void forgetPending() {
            pendingLogin = null;
            if (pendingPassword != null) {
                java.util.Arrays.fill(pendingPassword, '\0');
                pendingPassword = null;
            }
        }

        // ---- what the player does -----------------------------------------------------------------

        private void toggleSecret() {
            secretShown = !secretShown;
            passField.setEchoChar(secretShown ? (char) 0 : '•');
            refresh();
        }

        private void toggleKeep() {
            keep = !keep;
            refresh();
        }

        /** "Créer un compte" / "Mot de passe oublié ?": the site's own pages, in the player's browser. */
        private void browse(String path) {
            try {
                Desktop.getDesktop()
                    .browse(URI.create(site.siteUrl() + path));
            } catch (Exception e) {
                setError("Impossible d'ouvrir le navigateur : " + site.siteUrl() + path);
            }
        }

        private void backToCredentials() {
            if (busy) {
                return;
            }
            forgetPending();
            codeStep = false;
            error = "";
            fill(passField, "");
            codeField.clear();
            stepChanged();
        }

        private void setError(String message) {
            error = message;
            arrangeAndRefresh();
        }

        /** The wide button, or Entrée in a field. */
        private void submit() {
            if (busy) {
                return;
            }
            String login;
            char[] password;
            String code = null;
            if (codeStep) {
                code = codeField.digits();
                if (code.length() < 6) {
                    setError("Entre les 6 chiffres du code.");
                    return;
                }
                login = pendingLogin;
                password = pendingPassword == null ? new char[0] : pendingPassword.clone();
            } else {
                login = nameField.getText()
                    .trim();
                password = passField.getPassword();
                if (login.isEmpty() || password.length == 0) {
                    setError("Renseigne ton pseudo et ton mot de passe.");
                    (login.isEmpty() ? nameField : passField).requestFocusInWindow();
                    return;
                }
            }
            error = "";
            setBusy(true);
            String sentLogin = login;
            char[] sentPassword = password;
            String sentCode = code;
            boolean keepSession = keep;
            new SwingWorker<SiteAuth.Result, Void>() {

                @Override
                protected SiteAuth.Result doInBackground() {
                    return site.authenticate(sentLogin, new String(sentPassword), sentCode);
                }

                @Override
                protected void done() {
                    SiteAuth.Result result;
                    try {
                        result = get();
                    } catch (Exception e) {
                        result = null;
                    }
                    answered(result, sentLogin, sentPassword, keepSession);
                }
            }.execute();
        }

        /** The site's answer to submit(), back on the event thread. */
        private void answered(SiteAuth.Result result, String login, char[] password, boolean keepSession) {
            setBusy(false);
            if (!isVisible()) {
                java.util.Arrays.fill(password, '\0');
                return;
            }
            if (result == null) {
                java.util.Arrays.fill(password, '\0');
                setError(SiteAuth.MSG_UNREACHABLE);
                return;
            }
            switch (result.status) {
                case OK:
                    java.util.Arrays.fill(password, '\0');
                    if (!SiteAuth.playable(result.session.username)) {
                        // An account whose name the game can't take: no session is kept for it.
                        String token = result.session.token;
                        Thread goodbye = new Thread(() -> site.logout(token), "furymc-logout");
                        goodbye.setDaemon(true);
                        goodbye.start();
                        if (codeStep) {
                            forgetPending();
                            codeStep = false;
                            error = SiteAuth.MSG_BAD_NAME;
                            stepChanged();
                        } else {
                            fill(passField, "");
                            setError(SiteAuth.MSG_BAD_NAME);
                        }
                        return;
                    }
                    signedIn(result.session, keepSession);
                    return;
                case NEED_CODE:
                    forgetPending();
                    pendingLogin = login;
                    pendingPassword = password;
                    codeStep = true;
                    error = "";
                    fill(passField, "");
                    codeField.clear();
                    stepChanged();
                    return;
                default:
                    java.util.Arrays.fill(password, '\0');
                    if (codeStep) {
                        codeField.clear();
                        if (result.status != SiteAuth.Status.REFUSED || !SiteAuth.MSG_BAD_CODE.equals(result.message)) {
                            // Anything but a wrong code (wrong password after all, banned, site down)
                            // is said on the first step: that's where it can be acted on.
                            forgetPending();
                            codeStep = false;
                            error = result.message;
                            stepChanged();
                            return;
                        }
                    } else {
                        fill(passField, "");
                        if (secretShown) {
                            toggleSecret();
                        }
                    }
                    setError(result.message);
                    (codeStep ? codeField : passField).requestFocusInWindow();
            }
        }

        private void setBusy(boolean busy) {
            this.busy = busy;
            nameField.setEditable(!busy);
            nameField.setFocusable(!busy);
            passField.setEditable(!busy);
            passField.setFocusable(!busy);
            codeField.setFocusable(!busy);
            if (busy) {
                spinnerStart = System.nanoTime();
                if (mainCard.motion) {
                    spinner.start();
                }
                requestFocusInWindow();
            } else {
                spinner.stop();
            }
            arrangeAndRefresh();
        }

        /** After switching between the two steps: the right children showing, the keyboard where the
         *  player is about to type. */
        private void stepChanged() {
            nameField.setVisible(!codeStep);
            passField.setVisible(!codeStep);
            eye.setVisible(!codeStep);
            keepBox.setVisible(!codeStep);
            forgot.setVisible(!codeStep);
            create.setVisible(!codeStep);
            codeField.setVisible(codeStep);
            back.setVisible(codeStep);
            arrangeAndRefresh();
            if (codeStep) {
                codeField.requestFocusInWindow();
            } else if (nameField.getText()
                .trim()
                .isEmpty()) {
                nameField.requestFocusInWindow();
            } else {
                passField.requestFocusInWindow();
            }
        }

        // ---- layout -------------------------------------------------------------------------------

        private void arrangeAndRefresh() {
            revalidate();
            doLayout();
            refresh();
        }

        /** To call after changing anything the card draws: its pictures are thrown away and redone on
         *  the next paint. */
        void refresh() {
            inkKey = null;
            repaint();
        }

        private void repaintButton() {
            double s = mainCard.s;
            repaint(
                (int) Math.floor((LoginMock.X + LoginMock.LEFT) * s),
                (int) Math.floor(buttonY * s),
                (int) Math.ceil(LoginMock.INNER * s) + 1,
                (int) Math.ceil(LoginMock.BUTTON_H * s) + 1);
        }

        @Override
        public void doLayout() {
            if (getWidth() > 0) {
                arrange();
            }
        }

        /** The card's column, top to bottom (see {@link LoginMock}), then its children over the places
         *  it gives them. */
        private void arrange() {
            double s = mainCard.s;
            double content = codeStep
                ? LoginMock.CODE_STEP + LoginMock.BUTTON_Y + LoginMock.BUTTON_H + LoginMock.GAP + LoginMock.BACK_H
                : 2 * LoginMock.FIELD_STEP + LoginMock.ROW_H + LoginMock.GAP + LoginMock.BUTTON_Y + LoginMock.BUTTON_H
                    + LoginMock.GAP + LoginMock.FOOT_H;
            boolean alert = !error.isEmpty();
            cardH = LoginMock.TOP + LoginMock.HEAD + (alert ? LoginMock.ALERT_H + LoginMock.GAP : 0) + content
                + LoginMock.BOTTOM;
            cardTop = LoginMock.CENTER_Y - cardH / 2;
            double y = cardTop + LoginMock.TOP + LoginMock.HEAD;
            alertY = y;
            if (alert) {
                y += LoginMock.ALERT_H + LoginMock.GAP;
            }
            double left = LoginMock.X + LoginMock.LEFT;
            if (codeStep) {
                codeY = y;
                y += LoginMock.CODE_STEP;
                buttonY = y + LoginMock.BUTTON_Y;
                y = buttonY + LoginMock.BUTTON_H + LoginMock.GAP;
                footY = y;
                place(codeField, left, codeY + LoginMock.FIELD_Y, LoginMock.INNER, 52, 0);
                Label backLabel = label("Revenir aux identifiants", subStrongFont, 0);
                place(back, LoginMock.X + (LoginMock.W - backLabel.width) / 2 - 4, footY, backLabel.width + 8,
                    LoginMock.BACK_H, 0);
            } else {
                nameY = y;
                y += LoginMock.FIELD_STEP;
                passY = y;
                y += LoginMock.FIELD_STEP;
                rowY = y;
                y += LoginMock.ROW_H + LoginMock.GAP;
                buttonY = y + LoginMock.BUTTON_Y;
                y = buttonY + LoginMock.BUTTON_H + LoginMock.GAP;
                footY = y;
                placeField(nameField, nameY, LoginMock.NAME_ROOM);
                placeField(passField, passY, LoginMock.SECRET_ROOM);
                place(eye, LoginMock.X + LoginMock.EYE_X, passY + LoginMock.FIELD_Y + LoginMock.EYE_Y, LoginMock.EYE,
                    LoginMock.EYE, 6);
                place(keepBox, left, rowY, LoginMock.CHECK + 8 + label("Rester connecté", subFont, 0).width,
                    LoginMock.ROW_H, 1);
                double forgotW = label("Mot de passe oublié ?", subFont, 0).width;
                place(forgot, left + LoginMock.INNER - forgotW, rowY, forgotW, LoginMock.ROW_H, 1);
                double question = label("Pas encore de compte ? ", subFont, 0).width;
                double link = label("Créer un compte", subStrongFont, 0).width;
                place(create, LoginMock.X + (LoginMock.W - question - link) / 2 + question, footY, link,
                    LoginMock.FOOT_H, 1);
            }
            place(submit, left, buttonY, LoginMock.INNER, LoginMock.BUTTON_H, 0);
            place(minimize, Mock.MINIMIZE_X, Mock.ICON_Y, Mock.ICON, Mock.ICON, 7);
            place(close, Mock.CLOSE_X, Mock.ICON_Y, Mock.ICON, Mock.ICON, 7);
        }

        private void place(JComponent child, double x, double y, double w, double h, double slack) {
            double s = mainCard.s;
            int left = (int) Math.floor((x - slack) * s);
            int top = (int) Math.floor((y - slack) * s);
            child.setBounds(left, top, (int) Math.ceil((x + w + slack) * s) - left, (int) Math.ceil((y + h + slack) * s) - top);
        }

        /** A text field over the inside of its painted box: its first glyph and its baseline exactly
         *  where the mockup's input has them. */
        private void placeField(JTextField field, double groupY, double width) {
            double s = mainCard.s;
            Font font = Fonts.RAJDHANI_600.deriveFont((float) (15 * s));
            if (!font.equals(field.getFont())) {
                field.setFont(font);
            }
            FontMetrics metrics = field.getFontMetrics(font);
            int baseline = (int) Math.round((groupY + LoginMock.FIELD_Y + LoginMock.FIELD_BASELINE) * s);
            field.setBounds(
                (int) Math.floor((LoginMock.X + LoginMock.FIELD_TEXT_X) * s),
                baseline - metrics.getAscent(),
                (int) Math.ceil(width * s),
                metrics.getHeight());
        }

        /** Graphics for a child, in mockup coordinates from the window's corner (as MainCard's). */
        private Graphics2D mock(Graphics g, JComponent child) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.translate(-child.getX(), -child.getY());
            hints(g2);
            g2.scale(mainCard.s, mainCard.s);
            return g2;
        }

        // ---- painting -----------------------------------------------------------------------------

        private void fadeIn() {
            if (appearTimer != null) {
                appearTimer.stop();
            }
            if (!mainCard.motion) {
                appear = 1F;
                return;
            }
            // @keyframes cardIn: .35s ease-out, from transparent (the mockup's card also grows from 97%:
            // left out, its text fields are real components and don't scale).
            appear = 0F;
            long start = System.nanoTime();
            appearTimer = new Timer(16, null);
            appearTimer.addActionListener(e -> {
                double t = Math.min(1, (System.nanoTime() - start) / 0.35e9);
                appear = (float) (1 - (1 - t) * (1 - t));
                if (t >= 1) {
                    appearTimer.stop();
                }
                repaint();
            });
            appearTimer.start();
        }

        private void paintVeil(Graphics2D g) {
            Graphics2D g2 = (Graphics2D) g.create();
            hints(g2);
            g2.scale(mainCard.s, mainCard.s);
            double k = g2.getTransform()
                .getScaleX();
            // .veil { position: absolute; inset: 0; background: rgba(6,3,2,.74) } - inside the window's
            // own 1px border, which stays as bright as on the main screen.
            double line = hairline(k);
            Rectangle2D.Double window = snapBox(0, 0, Mock.W, Mock.H, k);
            g2.setColor(new Color(6, 3, 2, 189));
            g2.fill(rr(window.x + line, window.y + line, window.width - 2 * line, window.height - 2 * line, Mock.RADIUS - line));
            g2.dispose();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            hints(g2);
            g2.scale(mainCard.s, mainCard.s);
            double k = g2.getTransform()
                .getScaleX();
            if (k != layersDensity) {
                layersDensity = k;
                shadowsKey = null;
                inkKey = null;
            }
            paintVeil((Graphics2D) g);

            Rectangle2D.Double card = snapBox(LoginMock.X, cardTop, LoginMock.W, cardH, k);
            String geometry = card.y + "/" + card.height;
            if (!geometry.equals(shadowsKey)) {
                shadowsKey = geometry;
                // box-shadow: 0 30px 70px -20px rgba(0,0,0,.9), 0 0 0 1px rgba(0,0,0,.5),
                //             0 0 70px -24px rgba(255,90,43,.45)
                shadows = new Sprite[] {
                    mainCard.buildShadow(
                        k,
                        new Rectangle2D.Double(card.x + 20, card.y + 50, card.width - 40, card.height - 40),
                        35,
                        new Color(0, 0, 0, 230)),
                    mainCard.buildShadow(
                        k,
                        new Rectangle2D.Double(card.x + 24, card.y + 24, card.width - 48, card.height - 48),
                        35,
                        new Color(255, 90, 43, 115))};
            }
            String state = geometry + "/" + codeStep + busy + keep + secretShown + "/" + error + "/"
                + codeField.digits() + "/" + focusKey() + "/" + hoverKey();
            if (!state.equals(inkKey)) {
                inkKey = state;
                ink = mainCard.render(k, card.x - 48, card.y - 48, card.width + 96, card.height + 96, this::paintCard);
                bar = mainCard.render(k, 0, 0, Mock.W, 76, this::paintTopBar);
            }
            for (Sprite shadow : shadows) {
                mainCard.blit(g2, shadow, appear);
            }
            mainCard.blit(g2, ink, appear);
            if (busy) {
                paintSpinner(g2);
            }
            mainCard.blit(g2, bar, 1F);
            g2.dispose();
        }

        private String focusKey() {
            StringBuilder key = new StringBuilder();
            key.append(nameField.isFocusOwner() ? 'n' : '-')
                .append(passField.isFocusOwner() || eye.isFocusOwner() ? 'p' : '-')
                .append(codeField.isFocusOwner() ? 'c' : '-');
            for (Hot hot : new Hot[] {eye, keepBox, forgot, submit, create, back}) {
                key.append(hot.ring() ? 'r' : '-');
            }
            return key.toString();
        }

        private String hoverKey() {
            StringBuilder key = new StringBuilder();
            for (Hot hot : new Hot[] {eye, keepBox, forgot, submit, create, back, minimize, close}) {
                key.append(hot.hovered ? 'h' : '-')
                    .append(hot.pressed ? 'p' : '-');
            }
            return key.toString();
        }

        /** The brand and the three window glyphs, at full brightness over the veil. */
        private void paintTopBar(Graphics2D g2) {
            double k = g2.getTransform()
                .getScaleX();
            mainCard.paintBrand(g2);
            mainCard.paintBell(g2, k, false);
            strokeIcon(g2, Icons.MINIMIZE, Mock.MINIMIZE_X, Mock.ICON_Y, Mock.ICON, 2.4,
                alpha(INK, minimize.hovered ? 1 : 0.68), false);
            strokeIcon(g2, Icons.CLOSE, Mock.CLOSE_X, Mock.ICON_Y, Mock.ICON, 2.2,
                alpha(INK, close.hovered ? 1 : 0.68), false);
        }

        /** Everything the card shows, bar its two big shadows, what is typed in its fields and the
         *  spinner. */
        private void paintCard(Graphics2D g2) {
            double k = g2.getTransform()
                .getScaleX();
            double line = hairline(k);
            double left = LoginMock.X + LoginMock.LEFT;
            Rectangle2D.Double card = snapBox(LoginMock.X, cardTop, LoginMock.W, cardH, k);

            // form { background: linear-gradient(180deg, #1c0e0b, #120807); border: 1px solid
            // rgba(255,146,66,.24); border-radius: 14px } and the middle one of its three shadows.
            g2.setColor(new Color(0, 0, 0, 128));
            g2.fill(rr(card.x - line, card.y - line, card.width + 2 * line, card.height + 2 * line, LoginMock.RADIUS + line));
            g2.setPaint(
                cssGradient(card, 180, new float[] {0F, 1F}, new Color[] {new Color(0x1C, 0x0E, 0x0B), new Color(0x12, 0x08, 0x07)}));
            g2.fill(rr(card, LoginMock.RADIUS));
            border(g2, card, LoginMock.RADIUS, line, new Color(255, 146, 66, 61));

            double top = cardTop + LoginMock.TOP;
            if (codeStep) {
                // the shield: stroke #ff9452, 1.8
                AffineTransform saved = iconSpace(g2, left, top + LoginMock.MARK_Y, LoginMock.MARK);
                g2.setStroke(new BasicStroke(1.8F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.setColor(EMBER_BRIGHT);
                g2.draw(Icons.SHIELD_CHECK);
                g2.setTransform(saved);
                draw(g2, kernedLabel("VÉRIFICATION", titleFont, 1.14), LoginMock.X + LoginMock.TITLE_X,
                    top + LoginMock.TITLE_BASELINE, INK);
                draw(g2, label("Ton compte est protégé par un code", subFont, 0), LoginMock.X + LoginMock.TITLE_X,
                    top + LoginMock.SUB_BASELINE, INK_DIM);
            } else {
                // the flame, flat: #ff5a2b with a #ffd199 heart
                AffineTransform saved = iconSpace(g2, left, top + LoginMock.MARK_Y, LoginMock.MARK);
                g2.setColor(EMBER);
                g2.fill(Icons.FLAME);
                g2.setColor(new Color(0xFF, 0xD1, 0x99));
                g2.fill(Icons.FLAME_HEART);
                g2.setTransform(saved);
                draw(g2, kernedLabel("CONNEXION", titleFont, 1.14), LoginMock.X + LoginMock.TITLE_X,
                    top + LoginMock.TITLE_BASELINE, INK);
                Label lead = label("Avec ton compte ", subFont, 0);
                draw(g2, lead, LoginMock.X + LoginMock.TITLE_X, top + LoginMock.SUB_BASELINE, INK_DIM);
                draw(g2, label(siteName(), subStrongFont, 0), LoginMock.X + LoginMock.TITLE_X + lead.width,
                    top + LoginMock.SUB_BASELINE, EMBER_BRIGHT);
            }

            if (!error.isEmpty()) {
                // [role=alert] { background: rgba(255,80,70,.12); border: 1px solid rgba(255,110,100,.38);
                //                border-radius: 9px; color: #ffb3aa }
                Rectangle2D.Double box = snapBox(left, alertY, LoginMock.INNER, LoginMock.ALERT_H, k);
                g2.setColor(new Color(255, 80, 70, 31));
                g2.fill(rr(box, 9));
                border(g2, box, 9, line, new Color(255, 110, 100, 97));
                strokeIcon(g2, Icons.ALERT_CIRCLE, LoginMock.X + LoginMock.ALERT_ICON_X, alertY + LoginMock.ALERT_ICON_Y,
                    16, 2.2, alertInk, false);
                draw(g2, fitted(error, subStrongFont, LoginMock.INNER - 51), LoginMock.X + LoginMock.ALERT_TEXT_X,
                    alertY + LoginMock.ALERT_BASELINE, alertInk);
            }

            if (codeStep) {
                paintCodeStep(g2, k, line, left);
            } else {
                paintCredentials(g2, k, line, left);
            }
            paintButton(g2, k, line, left);
        }

        /** "furymc.fr" out of "https://furymc.fr". */
        private String siteName() {
            String name = site.siteUrl()
                .replaceFirst("^[a-zA-Z]+://", "");
            int slash = name.indexOf('/');
            return slash < 0 ? name : name.substring(0, slash);
        }

        /** {@code text}, cut with an ellipsis if it is wider than {@code width} (a message from the site
         *  could be anything). */
        private Label fitted(String text, Font font, double width) {
            Label label = label(text, font, 0);
            while (label.width > width && text.length() > 1) {
                text = text.substring(0, text.length() - 1);
                label = label(text + "…", font, 0);
            }
            return label;
        }

        private void paintLabel(Graphics2D g2, String text, double left, double groupY) {
            // label { font: 600 11.5px Rajdhani; letter-spacing: .14em; text-transform: uppercase }
            draw(g2, label(text, labelFont, 1.61), left, groupY + LoginMock.LABEL_BASELINE, INK_DIM);
        }

        /** .fld { background: rgba(255,255,255,.05); border: 1px solid rgba(255,255,255,.11);
         *         border-radius: 9px } :focus-within { border-color: rgba(255,148,82,.65);
         *         box-shadow: 0 0 0 3px rgba(255,90,43,.18) } */
        private void paintBox(Graphics2D g2, Rectangle2D.Double box, double line, boolean focused, boolean wrong,
            boolean filled) {
            if (focused) {
                g2.setColor(new Color(255, 90, 43, 46));
                Area ring = new Area(rr(box.x - 3, box.y - 3, box.width + 6, box.height + 6, 12));
                ring.subtract(new Area(rr(box, 9)));
                g2.fill(ring);
            }
            if (filled) {
                g2.setColor(new Color(255, 255, 255, 13));
                g2.fill(rr(box, 9));
            }
            Color edge = focused ? new Color(255, 148, 82, 166)
                : wrong ? new Color(255, 110, 100, 153) : filled ? new Color(255, 255, 255, 28) : null;
            if (edge != null) {
                border(g2, box, 9, line, edge);
            }
        }

        private void paintCredentials(Graphics2D g2, double k, double line, double left) {
            paintLabel(g2, "PSEUDO OU E-MAIL", left, nameY);
            paintBox(g2, snapBox(left, nameY + LoginMock.FIELD_Y, LoginMock.INNER, LoginMock.FIELD_H, k), line,
                nameField.isFocusOwner(), false, true);
            paintLabel(g2, "MOT DE PASSE", left, passY);
            paintBox(g2, snapBox(left, passY + LoginMock.FIELD_Y, LoginMock.INNER, LoginMock.FIELD_H, k), line,
                passField.isFocusOwner() || eye.isFocusOwner(), !error.isEmpty(), true);

            // the eye: 17px, stroke 2, .72 opaque until hovered
            double eyeX = LoginMock.X + LoginMock.EYE_X;
            double eyeY = passY + LoginMock.FIELD_Y + LoginMock.EYE_Y;
            strokeIcon(g2, Icons.EYE, eyeX, eyeY, LoginMock.EYE, 2, alpha(INK, eye.hovered ? 1 : 0.72), true);
            ring(g2, eye, eyeX - 6, eyeY - 6, LoginMock.EYE + 12, LoginMock.EYE + 12, 4, line);

            // input[type=checkbox] { 16px; accent-color: #ff5a2b; color-scheme: dark } as Chrome draws it
            Rectangle2D.Double check = snapBox(left, rowY + 1, LoginMock.CHECK, LoginMock.CHECK, k);
            if (keep) {
                g2.setColor(EMBER);
                g2.fill(rr(check, 2.5));
                AffineTransform saved = g2.getTransform();
                g2.translate(check.x, check.y);
                g2.setColor(new Color(59, 59, 59));
                g2.fill(Icons.TICK);
                g2.setTransform(saved);
            } else {
                g2.setColor(new Color(59, 59, 59));
                g2.fill(rr(check, 2.5));
                border(g2, check, 2.5, line, new Color(133, 133, 133));
            }
            ring(g2, keepBox, check.x, check.y, check.width, check.height, 2.5, line);
            draw(g2, label("Rester connecté", subFont, 0), LoginMock.X + LoginMock.CHECK_TEXT_X,
                rowY + LoginMock.ROW_BASELINE, INK_DIM);

            // a { color: #bb998b; text-decoration: underline; text-underline-offset: 3px }
            Label forgotLabel = label("Mot de passe oublié ?", subFont, 0);
            double forgotX = left + LoginMock.INNER - forgotLabel.width;
            Color forgotInk = forgot.hovered ? INK : INK_DIM;
            draw(g2, forgotLabel, forgotX, rowY + LoginMock.ROW_BASELINE, forgotInk);
            Rectangle2D.Double underline = snapBox(forgotX, rowY + LoginMock.ROW_BASELINE + 3, forgotLabel.width, 1, k);
            g2.setColor(forgotInk);
            g2.fill(new Rectangle2D.Double(underline.x, underline.y, underline.width, line));
            ring(g2, forgot, forgotX, rowY, forgotLabel.width, LoginMock.ROW_H, 2, line);

            // "Pas encore de compte ? Créer un compte": centered, the link in ember (a:hover #ffb98a)
            Label question = label("Pas encore de compte ? ", subFont, 0);
            Label link = label("Créer un compte", subStrongFont, 0);
            double footX = LoginMock.X + (LoginMock.W - question.width - link.width) / 2;
            draw(g2, question, footX, footY + LoginMock.FOOT_BASELINE, INK_DIM);
            draw(g2, link, footX + question.width, footY + LoginMock.FOOT_BASELINE,
                create.hovered ? new Color(0xFF, 0xB9, 0x8A) : EMBER_BRIGHT);
            ring(g2, create, footX + question.width, footY, link.width, LoginMock.FOOT_H, 2, line);
        }

        private void paintCodeStep(Graphics2D g2, double k, double line, double left) {
            paintLabel(g2, "CODE À 6 CHIFFRES DE TON APPLICATION", left, codeY);
            if (codeField.isFocusOwner()) {
                paintBox(g2, snapBox(left, codeY + LoginMock.FIELD_Y, LoginMock.INNER, 52, k), line, true, false, false);
            }
            String digits = codeField.digits();
            for (int i = 0; i < 6; i++) {
                double x = left + 1 + i * LoginMock.CODE_PITCH;
                paintBox(g2, snapBox(x, codeY + LoginMock.CODE_Y, LoginMock.CODE_W, LoginMock.CODE_H, k), line, false,
                    false, true);
                if (i < digits.length()) {
                    Label digit = label(digits.substring(i, i + 1), digitFont, 0);
                    draw(g2, digit, x + (LoginMock.CODE_W - digit.width) / 2,
                        codeY + LoginMock.CODE_Y + LoginMock.CODE_BASELINE, INK);
                }
            }
            // "Revenir aux identifiants": plain text button, .72 opaque until hovered
            Label backLabel = label("Revenir aux identifiants", subStrongFont, 0);
            double backX = LoginMock.X + (LoginMock.W - backLabel.width) / 2;
            draw(g2, backLabel, backX, footY + LoginMock.BACK_BASELINE, alpha(INK, back.hovered ? 1 : 0.72));
            ring(g2, back, backX - 4, footY, backLabel.width + 8, LoginMock.BACK_H, 3, line);
        }

        private void paintButton(Graphics2D g2, double k, double line, double left) {
            double y = buttonY + (submit.pressed && !busy ? 1 : 0);
            Rectangle2D.Double box = snapBox(left, y, LoginMock.INNER, LoginMock.BUTTON_H, k);
            double baseline = y + LoginMock.BUTTON_BASELINE;
            if (busy) {
                // [role=status] { background: linear-gradient(90deg, #5e150e, #a53c1c 70%, #b3623a);
                //                 border: 1px solid rgba(255,190,140,.3) } - the spinner turns live
                g2.setPaint(cssGradient(box, 90, new float[] {0F, 0.7F, 1F},
                    new Color[] {new Color(0x5E, 0x15, 0x0E), new Color(0xA5, 0x3C, 0x1C), new Color(0xB3, 0x62, 0x3A)}));
                g2.fill(rr(box, LoginMock.BUTTON_RADIUS));
                border(g2, box, LoginMock.BUTTON_RADIUS, line, new Color(255, 190, 140, 77));
                Label text = label("Connexion…", buttonFont, 0.465);
                double start = left + 1 + (LoginMock.INNER - 2 - 16 - 10 - text.width) / 2;
                draw(g2, text, start + 26, baseline, Color.WHITE);
                return;
            }
            // button { background: linear-gradient(90deg, #7e180f, #e04a1f 70%, #f07a3a); border: 1px solid
            //          rgba(255,190,140,.45); border-radius: 10px; box-shadow: 0 12px 26px -10px
            //          rgba(255,90,43,.6) } .act:hover { filter: brightness(1.14) }
            double glow = submit.hovered ? 1.14 : 1;
            mainCard.blit(
                g2,
                mainCard.buildShadow(
                    k,
                    new Rectangle2D.Double(box.x + 10, box.y + 22, box.width - 20, box.height - 20),
                    13,
                    brighter(new Color(255, 90, 43, 153), glow)),
                1F);
            g2.setPaint(cssGradient(box, 90, new float[] {0F, 0.7F, 1F},
                new Color[] {brighter(EMBER_DEEP, glow), brighter(new Color(0xE0, 0x4A, 0x1F), glow),
                    brighter(new Color(0xF0, 0x7A, 0x3A), glow)}));
            g2.fill(rr(box, LoginMock.BUTTON_RADIUS));
            border(g2, box, LoginMock.BUTTON_RADIUS, line, brighter(new Color(255, 190, 140, 115), glow));
            Label text = label(codeStep ? "Valider" : "Se connecter", buttonFont, 0.465);
            double start = left + 1 + (LoginMock.INNER - 2 - text.width - 9 - 17) / 2;
            draw(g2, text, start, baseline, Color.WHITE);
            strokeIcon(g2, Icons.ARROW_LOGIN, start + text.width + 9, y + 14.5, 17, 2.4, Color.WHITE, true);
            ring(g2, submit, box.x, box.y, box.width, box.height, LoginMock.BUTTON_RADIUS, line);
        }

        /** CSS {@code filter: brightness(f)} on one color. */
        private Color brighter(Color color, double factor) {
            return new Color(
                (int) Math.min(255, Math.round(color.getRed() * factor)),
                (int) Math.min(255, Math.round(color.getGreen() * factor)),
                (int) Math.min(255, Math.round(color.getBlue() * factor)),
                color.getAlpha());
        }

        /** :focus-visible { outline: 2px solid #ff9452; outline-offset: 2px } - around a control the
         *  keyboard (Tab) has brought the focus to. */
        private void ring(Graphics2D g2, Hot hot, double x, double y, double w, double h, double radius, double line) {
            if (!hot.ring()) {
                return;
            }
            double width = Math.max(line, 2);
            g2.setColor(EMBER_BRIGHT);
            g2.setStroke(new BasicStroke((float) width));
            g2.draw(rr(x - 2 - width / 2, y - 2 - width / 2, w + 4 + width, h + 4 + width, radius + 2 + width / 2));
        }

        /** .spin { 16px; border: 2px solid rgba(255,255,255,.35); border-top-color: #fff; border-radius:
         *  50%; animation: spin .8s linear infinite } - to the left of "Connexion…". */
        private void paintSpinner(Graphics2D g2) {
            Label text = label("Connexion…", buttonFont, 0.465);
            double x = LoginMock.X + LoginMock.LEFT + 1 + (LoginMock.INNER - 2 - 16 - 10 - text.width) / 2;
            double y = buttonY + 15;
            double turn = mainCard.motion ? (System.nanoTime() - spinnerStart) / 0.8e9 % 1 : 0;
            g2.setStroke(new BasicStroke(2F, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g2.setColor(new Color(255, 255, 255, 89));
            g2.draw(new Ellipse2D.Double(x + 1, y + 1, 14, 14));
            g2.setColor(Color.WHITE);
            g2.draw(new java.awt.geom.Arc2D.Double(x + 1, y + 1, 14, 14, 135 - 360 * turn, -90, java.awt.geom.Arc2D.OPEN));
        }

        // ---- the card's children ------------------------------------------------------------------

        /** A place of the card that answers the mouse and, for most, the keyboard: the eye, the tick
         *  box, the two links, the wide button, "Revenir aux identifiants" - and the window's minimize
         *  and close glyphs. It draws nothing itself: the overlay paints all of them, from their state. */
        private final class Hot extends JComponent {

            private final Runnable action;
            private boolean hovered;
            private boolean pressed;
            private boolean byKeyboard;

            Hot(String tooltip, boolean focusable, Runnable action) {
                this.action = action;
                setOpaque(false);
                setFocusable(focusable);
                setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
                if (tooltip != null) {
                    setToolTipText(tooltip);
                }
                addMouseListener(new MouseAdapter() {

                    @Override
                    public void mouseEntered(MouseEvent e) {
                        hovered = true;
                        refresh();
                    }

                    @Override
                    public void mouseExited(MouseEvent e) {
                        hovered = false;
                        pressed = false;
                        refresh();
                    }

                    @Override
                    public void mousePressed(MouseEvent e) {
                        pressed = true;
                        refresh();
                    }

                    @Override
                    public void mouseReleased(MouseEvent e) {
                        boolean fire = pressed && contains(e.getPoint());
                        pressed = false;
                        refresh();
                        if (fire) {
                            Hot.this.action.run();
                        }
                    }
                });
                addFocusListener(new FocusAdapter() {

                    @Override
                    public void focusGained(FocusEvent e) {
                        FocusEvent.Cause cause = e.getCause();
                        byKeyboard = cause == FocusEvent.Cause.TRAVERSAL || cause == FocusEvent.Cause.TRAVERSAL_FORWARD
                            || cause == FocusEvent.Cause.TRAVERSAL_BACKWARD;
                        refresh();
                    }

                    @Override
                    public void focusLost(FocusEvent e) {
                        byKeyboard = false;
                        refresh();
                    }
                });
                addKeyListener(new java.awt.event.KeyAdapter() {

                    @Override
                    public void keyPressed(java.awt.event.KeyEvent e) {
                        if (e.getKeyCode() == java.awt.event.KeyEvent.VK_ENTER
                            || e.getKeyCode() == java.awt.event.KeyEvent.VK_SPACE) {
                            Hot.this.action.run();
                        }
                    }
                });
            }

            boolean ring() {
                return byKeyboard && isFocusOwner();
            }
        }

        /** The pseudo's text field. Empty, it shows the mockup's placeholder; while it doesn't have the
         *  keyboard, what is typed in it is painted like every other label of the screen (see
         *  PseudoField, same idea). */
        private class LoginField extends JTextField {

            private final String hint;

            LoginField(String hint) {
                this.hint = hint;
                dress(this);
            }

            @Override
            protected void paintComponent(Graphics g) {
                paintField(g, this, hint, getText());
                if (isFocusOwner() && appear >= 1F) {
                    super.paintComponent(g);
                }
            }
        }

        /** The password's: dots, unless the eye was clicked. */
        private final class SecretField extends javax.swing.JPasswordField {

            private final String hint;

            SecretField(String hint) {
                this.hint = hint;
                dress(this);
                setEchoChar('•');
            }

            @Override
            protected void paintComponent(Graphics g) {
                char[] typed = getPassword();
                String shown;
                if (secretShown) {
                    shown = new String(typed);
                } else {
                    char[] dots = new char[typed.length];
                    java.util.Arrays.fill(dots, '•');
                    shown = new String(dots);
                }
                java.util.Arrays.fill(typed, '\0');
                paintField(g, this, hint, shown);
                if (isFocusOwner() && appear >= 1F) {
                    super.paintComponent(g);
                }
            }
        }

        /** input { background: none; border: 0; font: 600 15px Rajdhani; color: #f4e8dc } */
        private void dress(JTextField field) {
            field.setOpaque(false);
            field.setBorder(null);
            field.setForeground(INK);
            field.setCaretColor(EMBER_BRIGHT);
            field.setSelectionColor(alpha(EMBER, 0.45));
            field.setSelectedTextColor(Color.WHITE);
            field.setFont(Fonts.RAJDHANI_600.deriveFont((float) (15 * mainCard.s)));
            field.putClientProperty(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            field.addFocusListener(new FocusAdapter() {

                @Override
                public void focusGained(FocusEvent e) {
                    refresh();
                }

                @Override
                public void focusLost(FocusEvent e) {
                    refresh();
                }
            });
            field.getDocument()
                .addDocumentListener(new DocumentListener() {

                    @Override
                    public void insertUpdate(DocumentEvent e) {
                        typed();
                    }

                    @Override
                    public void removeUpdate(DocumentEvent e) {
                        typed();
                    }

                    @Override
                    public void changedUpdate(DocumentEvent e) {
                        typed();
                    }
                });
        }

        /** Typing takes the red line away - what it said is being dealt with. */
        private void typed() {
            if (!filling && !error.isEmpty() && !busy) {
                SwingUtilities.invokeLater(() -> {
                    if (!error.isEmpty() && !busy) {
                        setError("");
                    }
                });
            }
        }

        private void paintField(Graphics g, JTextField field, String hint, String shown) {
            boolean empty = shown.isEmpty();
            if (!empty && field.isFocusOwner() && appear >= 1F) {
                return;
            }
            Graphics2D g2 = mock(g, field);
            if (appear < 1F) {
                g2.setComposite(AlphaComposite.SrcOver.derive(appear));
            }
            double groupY = field == nameField ? nameY : passY;
            // input::placeholder { color: #a88a7d }
            draw(g2, fitted(empty ? hint : shown, fieldFont, field == nameField ? LoginMock.NAME_ROOM : LoginMock.SECRET_ROOM),
                LoginMock.X + LoginMock.FIELD_TEXT_X, groupY + LoginMock.FIELD_Y + LoginMock.FIELD_BASELINE,
                empty ? placeholder : INK);
            g2.dispose();
        }

        /** The two-factor code: six boxes that fill up as digits are typed (or pasted). The overlay
         *  paints them; this takes the keys. */
        private final class CodeField extends JComponent {

            private final StringBuilder typed = new StringBuilder();

            CodeField() {
                setOpaque(false);
                setFocusable(true);
                setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.TEXT_CURSOR));
                addMouseListener(new MouseAdapter() {

                    @Override
                    public void mousePressed(MouseEvent e) {
                        requestFocusInWindow();
                    }
                });
                addFocusListener(new FocusAdapter() {

                    @Override
                    public void focusGained(FocusEvent e) {
                        refresh();
                    }

                    @Override
                    public void focusLost(FocusEvent e) {
                        refresh();
                    }
                });
                addKeyListener(new java.awt.event.KeyAdapter() {

                    @Override
                    public void keyTyped(java.awt.event.KeyEvent e) {
                        if (busy) {
                            return;
                        }
                        char c = e.getKeyChar();
                        if (c >= '0' && c <= '9') {
                            add(String.valueOf(c));
                        }
                    }

                    @Override
                    public void keyPressed(java.awt.event.KeyEvent e) {
                        if (busy) {
                            return;
                        }
                        int key = e.getKeyCode();
                        if (key == java.awt.event.KeyEvent.VK_BACK_SPACE && typed.length() > 0) {
                            typed.setLength(typed.length() - 1);
                            changed();
                        } else if (key == java.awt.event.KeyEvent.VK_ENTER) {
                            submit();
                        } else if (key == java.awt.event.KeyEvent.VK_V && (e.isControlDown() || e.isMetaDown())) {
                            try {
                                Object pasted = java.awt.Toolkit.getDefaultToolkit()
                                    .getSystemClipboard()
                                    .getData(java.awt.datatransfer.DataFlavor.stringFlavor);
                                add(String.valueOf(pasted));
                            } catch (Exception clipboard) {
                                // Nothing to paste, or not text: nothing happens.
                            }
                        }
                    }
                });
            }

            private void add(String text) {
                for (int i = 0; i < text.length() && typed.length() < 6; i++) {
                    char c = text.charAt(i);
                    if (c >= '0' && c <= '9') {
                        typed.append(c);
                    }
                }
                changed();
            }

            private void changed() {
                if (!error.isEmpty()) {
                    setError("");
                } else {
                    refresh();
                }
            }

            String digits() {
                return typed.toString();
            }

            void clear() {
                typed.setLength(0);
            }
        }
    }

    /** The screens the nav rail switches between. HOME is the mockup's own screen (logo, link pills,
     *  tagline); the three others put a page in that column's place - see MainCard's "pages" section.
     *  Declared in the rail's order: a view's ordinal is the slot of its nav icon. */
    private enum View {
        HOME,
        NEWS,
        SHOP,
        DISCORD
    }

    /** Where the pages sit, in the same 1240 x 724.625 mockup px as {@link Mock} - there is no mockup
     *  of these screens, so they borrow the main screen's grid: left edge on the status row's, right
     *  margin equal to the space between the rail and that edge, bottom clear of the status row. */
    private static final class Page {

        static final double X = Mock.BAR_X;
        static final double RIGHT = Mock.W - (Mock.BAR_X - Mock.SIDEBAR_X - Mock.SIDEBAR_W);
        static final double W = RIGHT - X;
        static final double OVERLINE_BASELINE = 101;
        static final double TITLE_BASELINE = 133;
        static final double TOP = 158;
        static final double BOTTOM = 580;
        static final double H = BOTTOM - TOP;
        static final double GAP = 14;
        static final double RADIUS = 14;
        static final double MAIN_W = 592; // the big card on the left (featured news, Discord)
        static final double SIDE_X = X + MAIN_W + GAP;
        static final double SIDE_W = RIGHT - SIDE_X;
        static final int SIDE_ROWS = 3;
        static final int SHOP_COLUMNS = 3;
        static final int SHOP_ROWS = 2;
        static final double PICTURE_H = 190;

        private Page() {}
    }

    private static final String PAGES_FILE_ERROR = "pages.json : ";
    private static final long PAGES_FRESH_NANOS = 5 * 60 * 1_000_000_000L;
    private static final long PAGES_RETRY_NANOS = 15 * 1_000_000_000L;
    private static final long DISCORD_FRESH_NANOS = 2 * 60 * 1_000_000_000L;

    // What the pages show. Only ever touched on the EDT: the workers below hand their result back
    // through done(), and MainCard reads these while laying a page out.
    private PagesContent pagesContent; // null until a pages.json has been read
    private boolean pagesLoading;
    private String pagesError; // why the last attempt failed, null if it didn't
    private boolean pagesChecked; // an attempt has ended, well or not...
    private long pagesCheckedAt; // ...at this System.nanoTime()
    private DiscordStats discordStats; // null until Discord has answered for the current invite
    private boolean discordLoading;
    private long discordCheckedAt;
    private String discordCheckedFor;
    private final RemoteImages remoteImages = new RemoteImages();

    /** Reads pages.json again - unless that was done a moment ago and {@code force} isn't set: called
     *  when the main screen comes up and every time a page is opened, so a news item published while
     *  the launcher is running shows up without a restart, and without asking GitHub at every click.
     *  A failed attempt leaves whatever was read before on screen. */
    private void refreshPages(boolean force) {
        if (pagesLoading) {
            return;
        }
        long age = System.nanoTime() - pagesCheckedAt;
        if (!force && pagesChecked && age < (pagesError == null ? PAGES_FRESH_NANOS : PAGES_RETRY_NANOS)) {
            return;
        }
        pagesLoading = true;
        mainCard.contentChanged();
        new SwingWorker<PagesContent, Void>() {

            @Override
            protected PagesContent doInBackground() throws Exception {
                try {
                    return PagesContent.parse(new String(Web.get(PAGES_URL, 512 * 1024), StandardCharsets.UTF_8));
                } catch (IOException e) {
                    if ("HTTP 404".equals(e.getMessage())) {
                        // No pages.json published (yet): not an error to bother a player with - the
                        // pages show their "nothing here for now" selves, as with an empty file.
                        return PagesContent.parse("{}");
                    }
                    throw e;
                }
            }

            @Override
            protected void done() {
                pagesLoading = false;
                pagesChecked = true;
                pagesCheckedAt = System.nanoTime();
                try {
                    pagesContent = get();
                    pagesError = null;
                } catch (InterruptedException e) {
                    pagesError = "Chargement interrompu";
                } catch (java.util.concurrent.ExecutionException e) {
                    Throwable cause = e.getCause();
                    // A syntax error in pages.json is worth spelling out (the file is edited by hand, and
                    // whoever just edited it is probably the one looking at this screen); anything else
                    // is the network.
                    String detail = cause == null ? null : cause.getMessage();
                    boolean file =
                        cause instanceof IllegalArgumentException || (detail != null && detail.startsWith("HTTP "));
                    pagesError = file ? PAGES_FILE_ERROR + detail : "Connexion impossible";
                }
                mainCard.contentChanged();
                if (mainCard.view == View.DISCORD) {
                    refreshDiscordStats();
                }
            }
        }.execute();
    }

    /** Asks Discord how many people the server behind links.discord has - its public "get invite"
     *  endpoint, the one an invite link's own preview is built from: no token, no bot. Only while the
     *  Discord page is being looked at, and at most every couple of minutes. No answer simply means
     *  no counters on the page - the Rejoindre button never depends on this. */
    private void refreshDiscordStats() {
        String code = discordInviteCode(pagesContent == null ? null : pagesContent.discordUrl);
        if (code == null || discordLoading) {
            return;
        }
        if (code.equals(discordCheckedFor) && System.nanoTime() - discordCheckedAt < DISCORD_FRESH_NANOS) {
            return;
        }
        if (!code.equals(discordCheckedFor)) {
            discordStats = null;
        }
        discordLoading = true;
        discordCheckedFor = code;
        mainCard.contentChanged();
        new SwingWorker<DiscordStats, Void>() {

            @Override
            protected DiscordStats doInBackground() throws Exception {
                String url = "https://discord.com/api/v10/invites/" + code + "?with_counts=true";
                return DiscordStats.parse(new String(Web.get(url, 256 * 1024), StandardCharsets.UTF_8));
            }

            @Override
            protected void done() {
                discordLoading = false;
                discordCheckedAt = System.nanoTime();
                try {
                    discordStats = get();
                } catch (Exception e) {
                    // Offline, rate-limited, an expired invite: the page just goes without the numbers
                    // (or keeps the ones it already had).
                }
                mainCard.contentChanged();
            }
        }.execute();
    }

    /** The code of a Discord invite link ("https://discord.gg/abc" -> "abc"), or null if {@code url}
     *  isn't one. What comes out only holds letters, digits and dashes - it goes into a request URL. */
    private static String discordInviteCode(String url) {
        if (url == null) {
            return null;
        }
        Matcher invite = Pattern.compile("(?i)(?:discord\\.gg|discord(?:app)?\\.com/invite)/([a-z0-9-]{2,40})")
            .matcher(url);
        return invite.find() ? invite.group(1) : null;
    }

    /** {@code raw} as a link the launcher may open or fetch, or null if it isn't one: http(s) only,
     *  with a host. These come from pages.json and from Discord, i.e. from outside the launcher, and
     *  Desktop#browse would just as happily "open" a file: URL or a custom protocol. A bare
     *  "discord.gg/abc" is accepted too, it's what people copy. */
    private static String webUrl(String raw, boolean secureOnly) {
        if (raw == null || raw.trim()
            .isEmpty() || raw.length() > 600) {
            return null;
        }
        String url = raw.trim();
        if (!url.contains("://")) {
            url = "https://" + url;
        }
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme()
                .toLowerCase();
            boolean allowed = scheme.equals("https") || (!secureOnly && scheme.equals("http"));
            return allowed && uri.getHost() != null ? uri.toASCIIString() : null;
        } catch (java.net.URISyntaxException e) {
            return null;
        }
    }

    /** Text from outside the launcher (pages.json, Discord's server name) reduced to what the pages'
     *  typeface can draw: an emoji or a letter of another alphabet would otherwise show as an empty
     *  box. Line breaks are kept, every other kind of space becomes a plain one. Null if nothing is
     *  left. */
    private static String displayable(String text) {
        if (text == null) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        text.codePoints()
            .forEach(c -> {
                int type = Character.getType(c);
                if (c == '\n') {
                    out.append('\n');
                } else if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                    out.append(' ');
                } else if (type != Character.CONTROL && type != Character.FORMAT && Fonts.RAJDHANI_500.canDisplay(c)) {
                    out.appendCodePoint(c);
                }
            });
        String kept = out.toString()
            .replaceAll(" {2,}", " ")
            .trim();
        return kept.isEmpty() ? null : kept;
    }

    /** The width label(text, font, letterSpacing) would have, without building (or caching) its
     *  outline - what breaking a paragraph into lines asks for, word after word. */
    private static double advance(String text, Font font, double letterSpacing) {
        GlyphVector glyphs = font.createGlyphVector(LABEL_CONTEXT, text);
        int count = glyphs.getNumGlyphs();
        return glyphs.getGlyphPosition(count)
            .getX() + letterSpacing * count;
    }

    private static final String[] MONTHS = {"janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août",
        "septembre", "octobre", "novembre", "décembre"};

    /** "2026-12-05" -> "5 décembre 2026". The month names are spelled out here rather than asked of
     *  java.time, whose French ones depend on the locale data the bundled runtime happens to carry.
     *  Anything that isn't an ISO date is shown as written ("Cette semaine" is a fine date too). */
    private static String frenchDate(String date) {
        Matcher iso = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})")
            .matcher(date);
        if (!iso.matches()) {
            return date;
        }
        int month = Integer.parseInt(iso.group(2));
        int day = Integer.parseInt(iso.group(3));
        if (month < 1 || month > 12 || day < 1 || day > 31) {
            return date;
        }
        return (day == 1 ? "1er" : String.valueOf(day)) + " " + MONTHS[month - 1] + " " + iso.group(1);
    }

    /** 1204 -> "1 204". */
    private static String grouped(int count) {
        String digits = String.valueOf(count);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) {
                out.append(' ');
            }
            out.append(digits.charAt(i));
        }
        return out.toString();
    }

    private static Color mix(Color from, Color to, float amount) {
        return new Color(
            Math.round(from.getRed() + (to.getRed() - from.getRed()) * amount),
            Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * amount),
            Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * amount));
    }

    /** Opens {@code url} (already checked by {@link #webUrl}) in the player's browser. */
    private void openLink(String url) {
        if (url == null) {
            return;
        }
        try {
            Desktop.getDesktop()
                .browse(URI.create(url));
        } catch (Exception e) {
            setOperationStatus("Erreur : impossible d'ouvrir le navigateur");
        }
    }

    /** The few web requests the pages make: small, bounded in size and in time (the whole exchange,
     *  not just the connection - see UpdateManager#fetchManifest for what happens otherwise), and
     *  never on the EDT. */
    private static final class Web {

        private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

        private Web() {}

        static byte[] get(String url, int maxBytes) throws IOException, InterruptedException {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "FuryMcLauncher/" + LAUNCHER_VERSION)
                .GET()
                .build();
            java.util.concurrent.CompletableFuture<HttpResponse<byte[]>> pending =
                CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
            HttpResponse<byte[]> response;
            try {
                response = pending.get(20, java.util.concurrent.TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                pending.cancel(true);
                throw new IOException("délai dépassé");
            } catch (java.util.concurrent.ExecutionException e) {
                throw new IOException(String.valueOf(e.getCause()));
            }
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode());
            }
            if (response.body().length > maxBytes) {
                throw new IOException("réponse trop volumineuse");
            }
            return response.body();
        }
    }

    /** Just enough JSON for pages.json and Discord's reply. The project deliberately has no JSON
     *  library (see VersionManifest), and unlike the flat manifest these two are nested: a regex won't
     *  do. Objects come back as Map, arrays as List, numbers as Double, plus String, Boolean and null.
     *  A comma left after the last item is forgiven - pages.json is edited by hand - and what is wrong
     *  is reported with its line, for the same reason. */
    private static final class Json {

        private final String text;
        private int at;
        private int depth;

        private Json(String text) {
            this.text = text;
        }

        static Object parse(String text) {
            Json json = new Json(text.startsWith("﻿") ? text.substring(1) : text);
            Object value = json.value();
            json.blanks();
            if (json.at < json.text.length()) {
                throw json.error("texte en trop après la fin");
            }
            return value;
        }

        /** {@code value} if it's an object, else an empty one - lets the reader walk a file whose shape
         *  isn't the expected one without a check at every step. */
        static Map<?, ?> object(Object value) {
            return value instanceof Map ? (Map<?, ?>) value : new HashMap<String, Object>();
        }

        static List<?> array(Object value) {
            return value instanceof List ? (List<?>) value : new ArrayList<Object>();
        }

        /** A string - or a number, as text: {@code "price": 5} is as good as {@code "price": "5"} -
         *  trimmed and cut to {@code max} characters; null for anything else, or if empty. */
        static String text(Object value, int max) {
            String text = null;
            if (value instanceof String) {
                text = ((String) value).trim();
            } else if (value instanceof Double) {
                double number = (Double) value;
                text = number == Math.rint(number) && Math.abs(number) < 1e15 ? String.valueOf((long) number)
                    : String.valueOf(number);
            }
            if (text == null || text.isEmpty()) {
                return null;
            }
            return text.length() > max ? text.substring(0, max)
                .trim() + "…" : text;
        }

        static int whole(Object value, int otherwise) {
            return value instanceof Double ? (int) Math.max(0, Math.min(Integer.MAX_VALUE, (Double) value)) : otherwise;
        }

        private IllegalArgumentException error(String what) {
            int line = 1;
            for (int i = 0; i < at && i < text.length(); i++) {
                if (text.charAt(i) == '\n') {
                    line++;
                }
            }
            return new IllegalArgumentException(what + " (ligne " + line + ")");
        }

        private void blanks() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
                at++;
            }
        }

        private Object value() {
            blanks();
            if (at >= text.length()) {
                throw error("fin inattendue");
            }
            char c = text.charAt(at);
            if (c == '{') {
                return object();
            }
            if (c == '[') {
                return array();
            }
            if (c == '"') {
                return string();
            }
            for (String word : new String[] {"true", "false", "null"}) {
                if (text.startsWith(word, at)) {
                    at += word.length();
                    return word.equals("null") ? null : Boolean.valueOf(word);
                }
            }
            int start = at;
            while (at < text.length() && "+-.0123456789eE".indexOf(text.charAt(at)) >= 0) {
                at++;
            }
            try {
                return Double.valueOf(text.substring(start, at));
            } catch (NumberFormatException e) {
                at = start;
                throw error("valeur inattendue");
            }
        }

        private Map<String, Object> object() {
            if (++depth > 32) {
                throw error("imbrication trop profonde");
            }
            Map<String, Object> members = new LinkedHashMap<>();
            at++;
            while (true) {
                blanks();
                if (at < text.length() && text.charAt(at) == '}') {
                    at++;
                    depth--;
                    return members;
                }
                if (at >= text.length() || text.charAt(at) != '"') {
                    throw error("nom entre guillemets attendu");
                }
                String name = string();
                blanks();
                if (at >= text.length() || text.charAt(at) != ':') {
                    throw error("« : » attendu après \"" + name + "\"");
                }
                at++;
                members.put(name, value());
                separator('}');
            }
        }

        private List<Object> array() {
            if (++depth > 32) {
                throw error("imbrication trop profonde");
            }
            List<Object> items = new ArrayList<>();
            at++;
            while (true) {
                blanks();
                if (at < text.length() && text.charAt(at) == ']') {
                    at++;
                    depth--;
                    return items;
                }
                items.add(value());
                separator(']');
            }
        }

        /** After a member or an item: a comma, or the closing bracket (left for the caller to read). */
        private void separator(char closing) {
            blanks();
            if (at < text.length() && text.charAt(at) == ',') {
                at++;
            } else if (at >= text.length() || text.charAt(at) != closing) {
                throw error("« , » ou « " + closing + " » attendu");
            }
        }

        private String string() {
            StringBuilder out = new StringBuilder();
            at++;
            while (true) {
                if (at >= text.length()) {
                    throw error("guillemet fermant manquant");
                }
                char c = text.charAt(at++);
                if (c == '"') {
                    return out.toString();
                }
                if (c != '\\') {
                    out.append(c);
                    continue;
                }
                if (at >= text.length()) {
                    throw error("guillemet fermant manquant");
                }
                char escaped = text.charAt(at++);
                switch (escaped) {
                    case 'n':
                        out.append('\n');
                        break;
                    case 't':
                        out.append(' ');
                        break;
                    case 'r':
                    case 'b':
                    case 'f':
                        break;
                    case 'u':
                        if (at + 4 > text.length()) {
                            throw error("séquence \\u incomplète");
                        }
                        try {
                            out.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                        } catch (NumberFormatException e) {
                            throw error("séquence \\u invalide");
                        }
                        at += 4;
                        break;
                    default:
                        out.append(escaped); // \" \\ \/
                }
            }
        }
    }

    /** What pages.json says: the three links, the news, the shop's showcase and the Discord page's
     *  words. Every field is optional and unknown ones are ignored, so the file can grow without
     *  breaking the launchers already out there:
     *
     *  <pre>
     *  {
     *    "links": { "discord": "https://discord.gg/...", "site": "https://...", "shop": "https://..." },
     *    "news": [
     *      { "date": "2026-12-05", "tag": "Mise à jour", "title": "...", "text": "...",
     *        "image": "https://.../picture.png", "url": "https://..." }
     *    ],
     *    "shop": [
     *      { "name": "...", "price": "4,99 €", "text": "...", "icon": "award", "tag": "Populaire",
     *        "url": "https://..." }
     *    ],
     *    "discord": {
     *      "text": "...",
     *      "highlights": [ { "icon": "bell", "title": "...", "text": "..." } ]
     *    }
     *  }
     *  </pre>
     *
     *  <p>
     *  The pages show the first {@value #NEWS_SHOWN} news items (the very first one big, with its
     *  picture), the first {@value #SHOP_SHOWN} shop items and the first {@value Page#SIDE_ROWS}
     *  highlights, in the file's order. "icon" is one of the names in {@link Icons#named}. */
    private static final class PagesContent {

        static final int NEWS_SHOWN = 1 + Page.SIDE_ROWS;
        static final int SHOP_SHOWN = Page.SHOP_COLUMNS * Page.SHOP_ROWS;

        final String discordUrl;
        final String siteUrl;
        final String shopUrl;
        final List<NewsItem> news = new ArrayList<>();
        final List<ShopItem> shop = new ArrayList<>();
        final String discordText;
        final List<Highlight> highlights = new ArrayList<>();

        private PagesContent(Map<?, ?> root) {
            Map<?, ?> links = Json.object(root.get("links"));
            discordUrl = webUrl(Json.text(links.get("discord"), 600), false);
            siteUrl = webUrl(Json.text(links.get("site"), 600), false);
            shopUrl = webUrl(Json.text(links.get("shop"), 600), false);
            for (Object entry : Json.array(root.get("news"))) {
                Map<?, ?> item = Json.object(entry);
                String title = words(item.get("title"), 140);
                if (title != null && news.size() < NEWS_SHOWN) {
                    news.add(
                        new NewsItem(
                            words(item.get("date"), 40),
                            words(item.get("tag"), 28),
                            title,
                            words(item.get("text"), 1500),
                            webUrl(Json.text(item.get("image"), 600), true),
                            webUrl(Json.text(item.get("url"), 600), false)));
                }
            }
            for (Object entry : Json.array(root.get("shop"))) {
                Map<?, ?> item = Json.object(entry);
                String name = words(item.get("name"), 60);
                if (name != null && shop.size() < SHOP_SHOWN) {
                    shop.add(
                        new ShopItem(
                            name,
                            words(item.get("price"), 24),
                            words(item.get("text"), 400),
                            Json.text(item.get("icon"), 24),
                            words(item.get("tag"), 24),
                            webUrl(Json.text(item.get("url"), 600), false)));
                }
            }
            Map<?, ?> discord = Json.object(root.get("discord"));
            discordText = words(discord.get("text"), 600);
            for (Object entry : Json.array(discord.get("highlights"))) {
                Map<?, ?> item = Json.object(entry);
                String title = words(item.get("title"), 60);
                if (title != null && highlights.size() < Page.SIDE_ROWS) {
                    highlights
                        .add(new Highlight(Json.text(item.get("icon"), 24), title, words(item.get("text"), 400)));
                }
            }
        }

        /** A field that ends up drawn on a page (see displayable). */
        private static String words(Object value, int max) {
            return displayable(Json.text(value, max));
        }

        static PagesContent parse(String json) {
            Object root = Json.parse(json);
            if (!(root instanceof Map)) {
                throw new IllegalArgumentException("le fichier doit commencer par « { »");
            }
            return new PagesContent((Map<?, ?>) root);
        }
    }

    private static final class NewsItem {

        final String date;
        final String tag;
        final String title;
        final String text;
        final String imageUrl;
        final String url;

        NewsItem(String date, String tag, String title, String text, String imageUrl, String url) {
            this.date = date;
            this.tag = tag;
            this.title = title;
            this.text = text;
            this.imageUrl = imageUrl;
            this.url = url;
        }
    }

    private static final class ShopItem {

        final String name;
        final String price;
        final String text;
        final String icon;
        final String tag;
        final String url;

        ShopItem(String name, String price, String text, String icon, String tag, String url) {
            this.name = name;
            this.price = price;
            this.text = text;
            this.icon = icon;
            this.tag = tag;
            this.url = url;
        }
    }

    private static final class Highlight {

        final String icon;
        final String title;
        final String text;

        Highlight(String icon, String title, String text) {
            this.icon = icon;
            this.title = title;
            this.text = text;
        }
    }

    /** What Discord says about the server an invite leads to (GET /invites/{code}?with_counts=true):
     *  its name, its icon and two approximate head counts. */
    private static final class DiscordStats {

        final String name;
        final String iconUrl;
        final int members;
        final int online;

        private DiscordStats(String name, String iconUrl, int members, int online) {
            this.name = name;
            this.iconUrl = iconUrl;
            this.members = members;
            this.online = online;
        }

        static DiscordStats parse(String json) {
            Map<?, ?> invite = Json.object(Json.parse(json));
            Map<?, ?> guild = Json.object(invite.get("guild"));
            String id = Json.text(guild.get("id"), 32);
            String icon = Json.text(guild.get("icon"), 64);
            // Both go into a URL: digits only for the id, the hash's own alphabet for the icon.
            boolean hasIcon = id != null && icon != null && id.matches("\\d+") && icon.matches("[A-Za-z0-9_]+");
            return new DiscordStats(
                displayable(Json.text(guild.get("name"), 60)),
                hasIcon ? "https://cdn.discordapp.com/icons/" + id + "/" + icon + ".png?size=128" : null,
                Json.whole(invite.get("approximate_member_count"), -1),
                Json.whole(invite.get("approximate_presence_count"), -1));
        }
    }

    /** Pictures the pages show from the web (a news item's image, the Discord server's icon), fetched
     *  once each on a background thread. A picture is decoration: until it's there - or if it never
     *  comes - the page is simply laid out without it. EDT only, apart from the fetch itself. */
    private final class RemoteImages {

        private static final int MAX_BYTES = 4 * 1024 * 1024;
        private static final int MAX_SIDE = 4096;

        // url -> the picture; a null value means "asked for, not there (yet)"
        private final Map<String, BufferedImage> pictures = new HashMap<>();

        BufferedImage get(String url) {
            if (url == null) {
                return null;
            }
            if (pictures.containsKey(url)) {
                return pictures.get(url);
            }
            if (pictures.size() > 40) {
                pictures.clear();
            }
            pictures.put(url, null);
            Thread fetch = new Thread(() -> {
                BufferedImage picture = null;
                try {
                    picture = decode(Web.get(url, MAX_BYTES));
                } catch (Throwable t) {
                    // Unreachable, not an image, a format ImageIO doesn't read (WebP...): no picture.
                }
                BufferedImage result = picture;
                if (result != null) {
                    SwingUtilities.invokeLater(() -> {
                        pictures.put(url, result);
                        mainCard.contentChanged();
                    });
                }
            }, "furymc-picture");
            fetch.setDaemon(true);
            fetch.start();
            return null;
        }

        /** Checks the size announced in the file's header before decoding anything: a few kB of PNG
         *  can claim to be 30000 px wide. */
        private BufferedImage decode(byte[] bytes) throws IOException {
            try (javax.imageio.stream.ImageInputStream in =
                ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                java.util.Iterator<javax.imageio.ImageReader> readers = ImageIO.getImageReaders(in);
                if (!readers.hasNext()) {
                    return null;
                }
                javax.imageio.ImageReader reader = readers.next();
                try {
                    reader.setInput(in);
                    if (reader.getWidth(0) > MAX_SIDE || reader.getHeight(0) > MAX_SIDE) {
                        return null;
                    }
                    return reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
        }
    }

    /** Eases a hover highlight in and out instead of snapping it: 0 at rest, 1 fully lit, about a
     *  tenth of a second from one to the other. */
    private static final class HoverFade {

        private static final float STEP = 0.15F;

        private final Runnable onChange;
        private final Timer timer = new Timer(15, e -> step());
        private boolean lit;
        private float value;

        HoverFade(Runnable onChange) {
            this.onChange = onChange;
        }

        void set(boolean lit) {
            this.lit = lit;
            timer.start();
        }

        float value() {
            return value;
        }

        /** Unlit, now - for a component that has just been hidden. */
        void reset() {
            timer.stop();
            lit = false;
            value = 0F;
        }

        private void step() {
            value = lit ? Math.min(1F, value + STEP) : Math.max(0F, value - STEP);
            if (value == (lit ? 1F : 0F)) {
                timer.stop();
            }
            onChange.run();
        }
    }

    /** Something clickable on a page: a whole card (it only answers the mouse with a highlight - what
     *  the card shows is painted by MainCard, under it), or one of the two kinds of button, which paint
     *  themselves. Placed by MainCard on {@link #box}, in mockup px. */
    private final class PageSpot extends JComponent {

        static final int CARD = 0;
        static final int ACCENT = 1; // the mockup's .link-btn.accent, as on the Boutique pill
        static final int PRIMARY = 2; // filled like the Jouer button

        final Rectangle2D.Double box;
        private final int kind;
        private final String text;
        private final Shape icon;
        private final Runnable action;
        private final HoverFade hover = new HoverFade(this::repaint);
        private boolean pressed;
        private Sprite face; // a button's picture in the state below (cards have none)
        private float faceLit;
        private boolean facePressed;
        private double faceDensity;

        PageSpot(Rectangle2D.Double box, int kind, String text, Shape icon, Runnable action) {
            this.box = box;
            this.kind = kind;
            this.text = text;
            this.icon = icon;
            this.action = action;
            setOpaque(false);
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {

                @Override
                public void mouseEntered(MouseEvent e) {
                    hover.set(true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    pressed = false;
                    hover.set(false);
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    pressed = SwingUtilities.isLeftMouseButton(e);
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    boolean click = pressed && contains(e.getPoint());
                    pressed = false;
                    repaint();
                    if (click) {
                        PageSpot.this.action.run();
                    }
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = mainCard.mockGraphics(g, this);
            double k = g2.getTransform()
                .getScaleX();
            float lit = hover.value();
            if (kind == CARD) {
                // Nothing at rest; lit, a paler card with an ember edge.
                if (lit > 0 || pressed) {
                    g2.setComposite(AlphaComposite.SrcOver.derive(mainCard.viewFade));
                    Rectangle2D.Double edge = snapBox(box.x, box.y, box.width, box.height, k);
                    g2.setColor(pressed ? new Color(0, 0, 0, 30) : new Color(255, 255, 255, Math.round(10 * lit)));
                    g2.fill(rr(edge, Page.RADIUS));
                    border(g2, edge, Page.RADIUS, hairline(k), alpha(EMBER_BRIGHT, 0.5 * lit));
                }
                g2.dispose();
                return;
            }
            // A button is drawn once per state into a sprite and blitted from it, like Jouer: the embers
            // have a corner of it repainted many times a second, and a gradient filled piecemeal
            // doesn't come out exactly like the same gradient filled in one go.
            if (face == null || lit != faceLit || pressed != facePressed || k != faceDensity) {
                faceLit = lit;
                facePressed = pressed;
                faceDensity = k;
                face = mainCard.render(k, box.x, box.y, box.width, box.height, this::paintFace);
            }
            mainCard.blit(g2, face, mainCard.viewFade);
            g2.dispose();
        }

        private void paintFace(Graphics2D g2) {
            double k = g2.getTransform()
                .getScaleX();
            double line = hairline(k);
            float lit = hover.value();
            Rectangle2D.Double edge = snapBox(box.x, box.y, box.width, box.height, k);
            double radius = kind == ACCENT ? Mock.LINK_RADIUS : Mock.PLAY_RADIUS;
            Shape shape = rr(edge, radius);
            if (kind == ACCENT) {
                g2.setPaint(
                    cssGradient(
                        edge,
                        135,
                        new float[] {0F, 1F},
                        new Color[] {new Color(255, 90, 43, 71), new Color(126, 24, 15, 71)}));
                g2.fill(shape);
                g2.setColor(pressed ? new Color(0, 0, 0, 40) : new Color(255, 255, 255, Math.round(24 * lit)));
                g2.fill(shape);
                border(g2, edge, radius, line, alpha(EMBER_BRIGHT, 0.35 + 0.4 * lit));
            } else {
                // .play-fill's gradient, and .play-btn's border
                g2.setPaint(
                    cssGradient(edge, 90, new float[] {0F, 0.7F, 1F}, new Color[] {EMBER_DEEP, EMBER, EMBER_BRIGHT}));
                g2.fill(shape);
                g2.setColor(pressed ? new Color(0, 0, 0, 28) : new Color(255, 255, 255, Math.round(24 * lit)));
                g2.fill(shape);
                border(g2, edge, radius, line, alpha(EMBER_BRIGHT, 0.3 + 0.3 * lit));
            }
            // Label and icon, centered together.
            Color ink = kind == ACCENT ? EMBER_BRIGHT : Color.WHITE;
            double iconSize = kind == ACCENT ? 14 : 17;
            double gap = kind == ACCENT ? 8 : 10;
            double letterSpacing = kind == ACCENT ? 0.27 : 0.6;
            Label label = label(text, kind == ACCENT ? mainCard.linkFont : mainCard.buttonFont, letterSpacing);
            double width = label.width - letterSpacing + (icon == null ? 0 : gap + iconSize);
            double x = box.x + (box.width - width) / 2;
            double middle = box.y + box.height / 2;
            draw(g2, label, x, middle + (kind == ACCENT ? 4.6 : 5.3), ink);
            if (icon != null) {
                strokeIcon(
                    g2,
                    icon,
                    x + label.width - letterSpacing + gap,
                    middle - iconSize / 2,
                    iconSize,
                    2.2,
                    ink,
                    true);
            }
        }
    }

    /** Same flat-glyph treatment as {@link WindowControlButton}, but the glyph itself is Windows' own
     *  volume icon - Segoe Fluent Icons/Segoe MDL2 Assets (both ship with Windows 10/11) map the mute and
     *  full-volume speaker glyphs to U+E74F and U+E995, so no custom-drawn shape or image asset is
     *  needed to match the OS's own icon. */
    private static class SoundButton extends JButton {

        private static final String GLYPH_MUTED = "";
        private static final String GLYPH_ON = "";

        private boolean muted;
        private boolean hovered;

        SoundButton() {
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setPreferredSize(new Dimension(32, 32));
            setMaximumSize(getPreferredSize());
            addMouseListener(new MouseAdapter() {

                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    repaint();
                }
            });
        }

        void setMuted(boolean muted) {
            this.muted = muted;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(hovered ? Color.WHITE : new Color(255, 255, 255, 170));

            Font iconFont = new Font("Segoe Fluent Icons", Font.PLAIN, 18);
            if (!iconFont.canDisplay('')) {
                iconFont = new Font("Segoe MDL2 Assets", Font.PLAIN, 18);
            }
            g2.setFont(iconFont);

            String glyph = muted ? GLYPH_MUTED : GLYPH_ON;
            var metrics = g2.getFontMetrics();
            int x = (getWidth() - metrics.stringWidth(glyph)) / 2;
            int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            g2.drawString(glyph, x, y);
            g2.dispose();
        }
    }

    /** Compact draggable level bar next to the sound glyph - a plain mute toggle can only go all the way
     *  on or off, so this adds an actual 0-100% level the player can drag to. onDrag fires continuously
     *  while dragging (live audio feedback, not persisted); onCommit fires once on mouse release (what
     *  actually gets saved), so dragging doesn't hammer the properties file with a write per pixel. */
    private static class VolumeBar extends JComponent {

        private float value;
        java.util.function.Consumer<Float> onDrag;
        java.util.function.Consumer<Float> onCommit;

        VolumeBar(float initialValue) {
            this.value = initialValue;
            setPreferredSize(new Dimension(90, 32));
            setMaximumSize(getPreferredSize());
            setOpaque(false);

            MouseAdapter handler = new MouseAdapter() {

                @Override
                public void mousePressed(MouseEvent e) {
                    updateFromMouse(e.getX(), false);
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    updateFromMouse(e.getX(), false);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    updateFromMouse(e.getX(), true);
                }
            };
            addMouseListener(handler);
            addMouseMotionListener(handler);
        }

        private void updateFromMouse(int x, boolean commit) {
            value = Math.max(0F, Math.min(1F, x / (float) getWidth()));
            repaint();
            if (commit) {
                if (onCommit != null) {
                    onCommit.accept(value);
                }
            } else if (onDrag != null) {
                onDrag.accept(value);
            }
        }

        void setValue(float value) {
            this.value = Math.max(0F, Math.min(1F, value));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int width = getWidth();
            int trackHeight = 4;
            int y = getHeight() / 2 - trackHeight / 2;

            g2.setColor(new Color(255, 255, 255, 60));
            g2.fillRoundRect(0, y, width, trackHeight, trackHeight, trackHeight);

            int filledWidth = Math.round(width * value);
            g2.setColor(GOLD);
            g2.fillRoundRect(0, y, Math.max(trackHeight, filledWidth), trackHeight, trackHeight, trackHeight);

            int handleD = 12;
            int handleX = Math.max(0, Math.min(width - handleD, filledWidth - handleD / 2));
            g2.setColor(GOLD);
            g2.fillOval(handleX, getHeight() / 2 - handleD / 2, handleD, handleD);

            g2.dispose();
        }
    }

    /** Real Minecraft Server List Ping (the same handshake+status protocol every vanilla/modded 1.7+
     *  server answers, version-agnostic by design) against the actual FuryMc server - feeds the status
     *  row's player count (see refreshStatusRow) with a REAL number, never a fabricated
     *  one. Re-pings every PING_INTERVAL_MS on its own daemon thread; a failed ping (server down, bad
     *  network) just reports offline rather than retrying aggressively or crashing the launcher. */
    private static class ServerStatusPinger {

        private static final long PING_INTERVAL_MS = 30_000;
        private static final int SOCKET_TIMEOUT_MS = 4_000;

        private final java.util.function.Supplier<String> addressSupplier;
        private volatile boolean running;
        private Thread thread;

        ServerStatusPinger(java.util.function.Supplier<String> addressSupplier) {
            this.addressSupplier = addressSupplier;
        }

        void start(java.util.function.BiConsumer<Boolean, Integer> onResult) {
            running = true;
            thread = new Thread(() -> {
                while (running) {
                    pingOnce(onResult);
                    try {
                        Thread.sleep(PING_INTERVAL_MS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            }, "server-status-ping");
            thread.setDaemon(true);
            thread.start();
        }

        void stop() {
            running = false;
            if (thread != null) {
                thread.interrupt();
            }
        }

        private void pingOnce(java.util.function.BiConsumer<Boolean, Integer> onResult) {
            String hostPort = addressSupplier.get();
            int colon = hostPort.lastIndexOf(':');
            String host = colon > 0 ? hostPort.substring(0, colon) : hostPort;
            int port = colon > 0 ? parsePort(hostPort.substring(colon + 1)) : 25565;

            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), SOCKET_TIMEOUT_MS);
                socket.setSoTimeout(SOCKET_TIMEOUT_MS);
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                DataInputStream in = new DataInputStream(socket.getInputStream());

                ByteArrayOutputStream handshake = new ByteArrayOutputStream();
                writeVarInt(handshake, 0x00);
                writeVarInt(handshake, 47);
                writeString(handshake, host);
                handshake.write((port >> 8) & 0xFF);
                handshake.write(port & 0xFF);
                writeVarInt(handshake, 1);
                writePacket(out, handshake.toByteArray());

                ByteArrayOutputStream statusRequest = new ByteArrayOutputStream();
                writeVarInt(statusRequest, 0x00);
                writePacket(out, statusRequest.toByteArray());

                readVarInt(in);
                readVarInt(in);
                int jsonLength = readVarInt(in);
                byte[] jsonBytes = new byte[jsonLength];
                in.readFully(jsonBytes);
                String json = new String(jsonBytes, StandardCharsets.UTF_8);

                Matcher m = Pattern.compile("\"online\"\\s*:\\s*(\\d+)").matcher(json);
                int online = m.find() ? Integer.parseInt(m.group(1)) : 0;
                onResult.accept(true, online);
            } catch (Exception e) {
                onResult.accept(false, 0);
            }
        }

        private static int parsePort(String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException e) {
                return 25565;
            }
        }

        private static void writeVarInt(OutputStream out, int value) throws IOException {
            while (true) {
                if ((value & ~0x7F) == 0) {
                    out.write(value);
                    return;
                }
                out.write((value & 0x7F) | 0x80);
                value >>>= 7;
            }
        }

        private static void writeString(OutputStream out, String s) throws IOException {
            byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
            writeVarInt(out, bytes.length);
            out.write(bytes);
        }

        private static void writePacket(DataOutputStream out, byte[] payload) throws IOException {
            ByteArrayOutputStream framed = new ByteArrayOutputStream();
            writeVarInt(framed, payload.length);
            framed.write(payload);
            out.write(framed.toByteArray());
            out.flush();
        }

        private static int readVarInt(DataInputStream in) throws IOException {
            int value = 0;
            int position = 0;
            while (true) {
                int currentByte = in.readUnsignedByte();
                value |= (currentByte & 0x7F) << position;
                if ((currentByte & 0x80) == 0) {
                    break;
                }
                position += 7;
                if (position >= 32) {
                    throw new IOException("VarInt too big");
                }
            }
            return value;
        }
    }

    /** Streams PCM in small chunks on a dedicated thread instead of handing the whole track to a
     *  javax.sound.sampled.Clip at once - see the note on {@link #startBackgroundMusic()} for why. Gain
     *  is applied here in software (each signed 16-bit sample scaled by the current volume) rather than
     *  through a mixer control, since {@code volume} is read fresh for every chunk. */
    private static class MusicPlayer {

        private static final int CHUNK_FRAMES = 2048;

        private final byte[] pcm;
        private final AudioFormat format;
        private volatile float volume;
        private volatile boolean running;

        MusicPlayer(byte[] pcm, AudioFormat format, float initialVolume) {
            this.pcm = pcm;
            this.format = format;
            this.volume = initialVolume;
        }

        void setVolume(float volume) {
            this.volume = volume;
        }

        void start() {
            running = true;
            Thread thread = new Thread(this::run, "music-player");
            thread.setDaemon(true);
            thread.start();
        }

        /** Signals run()'s loop to exit and close the line on its own thread - the only safe way to
         *  release a SourceDataLine, since javax.sound.sampled isn't thread-safe for concurrent
         *  close()/write() calls from different threads. */
        void stop() {
            running = false;
        }

        private void run() {
            try {
                SourceDataLine line = AudioSystem.getSourceDataLine(format);
                line.open(format);
                line.start();

                int chunkBytes = CHUNK_FRAMES * format.getFrameSize();
                byte[] chunk = new byte[chunkBytes];
                int position = 0;

                while (running) {
                    int toCopy = Math.min(chunkBytes, pcm.length - position);
                    System.arraycopy(pcm, position, chunk, 0, toCopy);
                    applyGain(chunk, toCopy, volume);
                    line.write(chunk, 0, toCopy);
                    position += toCopy;
                    if (position >= pcm.length) {
                        position = 0;
                    }
                }
                line.drain();
                line.close();
            } catch (LineUnavailableException e) {
                // No music is a cosmetic loss, not worth failing the launcher over.
            } catch (Throwable t) {
                // Same reasoning as above, just widened to Throwable: a GraalVM native-image build
                // throws a plain java.lang.Error ("Can't find java.home") from deep inside
                // AudioSystem's service-provider lookup (com.sun.media.sound.JSSecurityManager
                // assumes a real JDK install with a resolvable java.home, which a native image
                // doesn't have) instead of the checked LineUnavailableException above - on a plain
                // `java -jar` launch this path is never hit, but this thread's own uncaught
                // exceptions still shouldn't ever surface as a fatal launcher error either way.
            }
        }

        /** In-place scale of each signed 16-bit little-endian sample - matches the PCM_SIGNED stereo
         *  16-bit format the track is authored in (see the format assertion in startBackgroundMusic). */
        private static void applyGain(byte[] chunk, int length, float volume) {
            for (int i = 0; i + 1 < length; i += 2) {
                short sample = (short) ((chunk[i] & 0xFF) | (chunk[i + 1] << 8));
                short scaled = (short) Math.round(sample * volume);
                chunk[i] = (byte) (scaled & 0xFF);
                chunk[i + 1] = (byte) (scaled >> 8);
            }
        }
    }

    /** Same purple/gold gradient look as the in-game Advanced Enchanting GUI button, so the launcher and
     *  the mod's own custom UI feel like one product. */
    private static class StyledButton extends JButton {

        private boolean hovered;

        StyledButton(String text) {
            super(text);
            setFont(new Font("Segoe UI", Font.BOLD, 18));
            setForeground(Color.WHITE);
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setPreferredSize(new Dimension(200, 48));
            addMouseListener(new MouseAdapter() {

                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            Color top = hovered ? new Color(0xFF, 0x7A, 0x45) : new Color(0xB5, 0x34, 0x1C);
            Color bottom = hovered ? new Color(0xB5, 0x34, 0x1C) : new Color(0x6E, 0x16, 0x0D);
            Color border = hovered ? GOLD : new Color(0xE0, 0x9A, 0x6A);

            g2.setPaint(new java.awt.GradientPaint(0, 0, top, 0, getHeight(), bottom));
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            g2.setColor(border);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);

            g2.setFont(getFont());
            g2.setColor(getForeground());
            var metrics = g2.getFontMetrics();
            int textX = (getWidth() - metrics.stringWidth(getText())) / 2;
            int textY = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            g2.drawString(getText(), textX, textY);
            g2.dispose();
        }
    }

    /** RAM allocation dialog - a dark rounded panel over a dimmed backdrop, matching the in-game
     *  Advanced Enchanting/Crafting table GUIs' look. */
    /** Paramètres dialog - RAM slider (unchanged), plus volume + "ouvrir le dossier d'installation" moved
     *  in here from the old wide sidebar's icon row (2026-12 DA refonte - the new main screen has no room
     *  left for them, see MainCard). musicPlayer may be null if music failed to
     *  start (see startBackgroundMusic) - the volume controls still work, they just have nothing to
     *  actually apply gain to. */
    private static class SettingsDialog extends JDialog {

        SettingsDialog(JFrame owner, LauncherConfig config, MusicPlayer musicPlayer, Runnable openFolderAction) {
            super(owner, "Paramètres", true);
            setUndecorated(true);
            // Deliberately no setBackground(alpha=0) here (unlike the alpha-less setShape-only pattern
            // used by the main window at line ~186): a fully transparent background forces AWT into
            // Windows' PERPIXEL_TRANSLUCENT path, which routes through sun.awt.windows.TranslucentWindowPainter -
            // a class that throws NoSuchMethodError in this GraalVM native-image build (missing native
            // JNI method binding), freezing the AWT event thread entirely. setShape() alone (below) still
            // gives the rounded-corner clip via the simpler PERPIXEL_TRANSPARENT path, which works fine.

            RoundedPanel content = new RoundedPanel();
            content.setLayout(new GridBagLayout());
            content.setPreferredSize(new Dimension(480, 420));
            setContentPane(content);

            GridBagConstraints gbc = new GridBagConstraints();
            gbc.gridx = 0;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            gbc.insets = new Insets(6, 32, 6, 32);

            JLabel titleLabel = new JLabel("PARAMÈTRES");
            titleLabel.setHorizontalAlignment(SwingConstants.CENTER);
            titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 22));
            titleLabel.setForeground(Color.WHITE);
            gbc.gridy = 0;
            gbc.insets = new Insets(26, 32, 18, 32);
            content.add(titleLabel, gbc);

            JLabel ramLabel = new JLabel();
            ramLabel.setFont(new Font("Segoe UI", Font.BOLD, 13));
            ramLabel.setForeground(Color.WHITE);
            gbc.gridy = 1;
            gbc.insets = new Insets(0, 32, 6, 32);
            content.add(ramLabel, gbc);

            int initialRamMb = config.getRamMb();
            RamSlider ramSlider = new RamSlider(
                LauncherConfig.MIN_RAM_MB / 512,
                LauncherConfig.MAX_RAM_MB / 512,
                initialRamMb / 512);
            updateRamLabel(ramLabel, ramSlider.getValue() * 512);
            ramSlider.setOnChange(value -> updateRamLabel(ramLabel, value * 512));
            gbc.gridy = 2;
            gbc.insets = new Insets(0, 32, 22, 32);
            content.add(ramSlider, gbc);

            JLabel volumeLabel = new JLabel("VOLUME DE LA MUSIQUE");
            volumeLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
            volumeLabel.setForeground(INK_DIM);
            gbc.gridy = 3;
            gbc.insets = new Insets(0, 32, 8, 32);
            content.add(volumeLabel, gbc);

            JPanel soundRow = new JPanel();
            soundRow.setOpaque(false);
            soundRow.setLayout(new BoxLayout(soundRow, BoxLayout.X_AXIS));
            float initialVolume = config.getMusicVolume();
            float[] lastNonZero = {initialVolume > 0F ? initialVolume : 0.7F};

            SoundButton soundButton = new SoundButton();
            soundButton.setMuted(initialVolume <= 0.0001F);
            VolumeBar volumeBar = new VolumeBar(initialVolume);

            java.util.function.BiConsumer<Float, Boolean> applyVolume = (volume, persist) -> {
                float v = Math.max(0F, Math.min(1F, volume));
                if (v > 0F) {
                    lastNonZero[0] = v;
                }
                if (musicPlayer != null) {
                    musicPlayer.setVolume(v);
                }
                soundButton.setMuted(v <= 0.0001F);
                volumeBar.setValue(v);
                if (persist) {
                    config.setMusicVolume(v);
                    config.save();
                }
            };
            soundButton.addActionListener(e -> {
                float current = config.getMusicVolume();
                float next = current > 0.0001F ? 0F : lastNonZero[0];
                applyVolume.accept(next, true);
            });
            volumeBar.onDrag = v -> applyVolume.accept(v, false);
            volumeBar.onCommit = v -> applyVolume.accept(v, true);

            soundRow.add(soundButton);
            soundRow.add(volumeBar);
            gbc.gridy = 4;
            gbc.insets = new Insets(0, 32, 22, 32);
            content.add(soundRow, gbc);

            JButton folderButton = new SolidButton("Ouvrir le dossier d'installation", new Color(0x3A, 0x38, 0x40));
            folderButton.setPreferredSize(new Dimension(416, 40));
            folderButton.addActionListener(e -> openFolderAction.run());
            gbc.gridy = 5;
            gbc.insets = new Insets(0, 32, 22, 32);
            content.add(folderButton, gbc);

            JPanel buttonRow = new JPanel(new java.awt.GridLayout(1, 2, 14, 0));
            buttonRow.setOpaque(false);
            JButton saveButton = new SolidButton("Sauvegarder", new Color(0x2F, 0x6F, 0xE0));
            saveButton.addActionListener(e -> {
                config.setRamMb(ramSlider.getValue() * 512);
                config.save();
                dispose();
            });
            JButton backButton = new SolidButton("Retour", new Color(0xD9, 0x4A, 0x4A));
            backButton.addActionListener(e -> dispose());
            buttonRow.add(saveButton);
            buttonRow.add(backButton);
            gbc.gridy = 6;
            gbc.insets = new Insets(0, 32, 28, 32);
            content.add(buttonRow, gbc);

            pack();
            setShape(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), CORNER_RADIUS, CORNER_RADIUS));
            setLocationRelativeTo(owner);
        }

        private static void updateRamLabel(JLabel label, int ramMb) {
            label.setText(String.format("RAM : %.1f Go", ramMb / 1024.0));
        }
    }

    /** Flat, custom-painted slider (orange fill, dark track, white thumb) - Swing's default JSlider
     *  brings the OS look and feel with it, which clashes badly with the rest of this UI. */
    private static class RamSlider extends JComponent {

        private static final Color TRACK = new Color(0x3A, 0x38, 0x40);
        private static final Color FILL = new Color(0xFF, 0x7A, 0x1F);
        private static final int THUMB_D = 20;
        private static final int TRACK_H = 6;

        private final int min;
        private final int max;
        private int value;
        private java.util.function.IntConsumer onChange;

        RamSlider(int min, int max, int initial) {
            this.min = min;
            this.max = max;
            this.value = initial;
            setPreferredSize(new Dimension(360, THUMB_D + 4));
            MouseAdapter drag = new MouseAdapter() {

                @Override
                public void mousePressed(MouseEvent e) {
                    setValueFromX(e.getX());
                }
            };
            addMouseListener(drag);
            addMouseMotionListener(new MouseMotionAdapter() {

                @Override
                public void mouseDragged(MouseEvent e) {
                    setValueFromX(e.getX());
                }
            });
        }

        void setOnChange(java.util.function.IntConsumer onChange) {
            this.onChange = onChange;
        }

        int getValue() {
            return value;
        }

        private void setValueFromX(int x) {
            int usable = Math.max(1, getWidth() - THUMB_D);
            double ratio = Math.max(0, Math.min(1, (x - THUMB_D / 2.0) / usable));
            value = min + (int) Math.round(ratio * (max - min));
            repaint();
            if (onChange != null) {
                onChange.accept(value);
            }
        }

        private int thumbX() {
            int usable = getWidth() - THUMB_D;
            double ratio = (value - min) / (double) (max - min);
            return (int) Math.round(ratio * usable) + THUMB_D / 2;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int trackY = getHeight() / 2 - TRACK_H / 2;
            int thumbX = thumbX();

            g2.setColor(TRACK);
            g2.fillRoundRect(THUMB_D / 2, trackY, getWidth() - THUMB_D, TRACK_H, TRACK_H, TRACK_H);

            g2.setColor(FILL);
            g2.fillRoundRect(THUMB_D / 2, trackY, Math.max(TRACK_H, thumbX - THUMB_D / 2), TRACK_H, TRACK_H, TRACK_H);

            g2.setColor(Color.WHITE);
            g2.fillOval(thumbX - THUMB_D / 2, getHeight() / 2 - THUMB_D / 2, THUMB_D, THUMB_D);
            g2.setColor(FILL);
            g2.setStroke(new java.awt.BasicStroke(2F));
            g2.drawOval(thumbX - THUMB_D / 2 + 1, getHeight() / 2 - THUMB_D / 2 + 1, THUMB_D - 2, THUMB_D - 2);
            g2.dispose();
        }
    }

    /** Dark rounded card with the same gold/purple gradient border as the main window - used as the
     *  Paramètres dialog's content pane. Must stay non-opaque: an opaque JPanel's own default paint
     *  fills its full rectangular bounds with the L&F's background color *after* paintComponent runs,
     *  which would paint right over the rounded corners with a plain square. */
    private static class RoundedPanel extends JPanel {

        RoundedPanel() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            g2.setColor(PANEL_DARK);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), CORNER_RADIUS, CORNER_RADIUS);

            g2.setStroke(new BasicStroke(3F));
            g2.setPaint(
                new java.awt.GradientPaint(0, 0, GOLD, getWidth(), getHeight(), EMBER_DEEP));
            g2.draw(
                new RoundRectangle2D.Double(1.5, 1.5, getWidth() - 3, getHeight() - 3, CORNER_RADIUS, CORNER_RADIUS));
            g2.dispose();
        }
    }

    private static class SolidButton extends JButton {

        private final Color base;

        SolidButton(String text, Color base) {
            super(text);
            this.base = base;
            setFont(new Font("Segoe UI", Font.BOLD, 14));
            setForeground(Color.WHITE);
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setPreferredSize(new Dimension(160, 40));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(base);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
            g2.setFont(getFont());
            g2.setColor(getForeground());
            var metrics = g2.getFontMetrics();
            int textX = (getWidth() - metrics.stringWidth(getText())) / 2;
            int textY = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            g2.drawString(getText(), textX, textY);
            g2.dispose();
        }
    }

    public static void main(String[] args) {
        // Must be the very first thing that runs, before any AWT/Swing class is touched: a
        // GraalVM native-image build of this class defaults java.awt.headless to true (unlike a
        // plain `java -jar` launch, which correctly auto-detects the real desktop session) -
        // GraphicsEnvironment caches the headless flag in a static initializer on first use, so
        // setting this after any AWT class has loaded would be too late.
        System.setProperty("java.awt.headless", "false");

        // Same native-image-only gap: a native image has no real JDK install, so java.home comes
        // back null. javax.sound.sampled's service-provider lookup (com.sun.media.sound.
        // JSSecurityManager) throws a plain Error ("Can't find java.home ??") the instant it's
        // null, before it even gets to gracefully handling a missing <java.home>/conf/sound.
        // properties file - any non-null path satisfies that check (the sound.properties read
        // itself already tolerates not finding the file). MusicPlayer.run()'s own Throwable catch
        // is the real safety net if this property trick ever stops being enough on some future
        // GraalVM version - see its comment.
        if (System.getProperty("java.home") == null) {
            System.setProperty("java.home", System.getProperty("user.dir"));
        }

        // A jpackage app-image has no console attached when double-clicked, so an uncaught exception
        // here would otherwise vanish completely - the exact "nothing happens when I open it" symptom
        // this is meant to rule out. Anything that goes wrong from this point on, on any thread, gets a
        // visible dialog (JOptionPane, since it doesn't depend on our own icon/background resources
        // loading successfully) and a line in %APPDATA%/.furymc/launcher-error.log.
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> reportFatalError(e));
        try {
            // The window must appear unconditionally and immediately - it must never be gated behind a
            // network call. startUpdateSequence runs off the EDT precisely so that a slow/hung manifest
            // fetch (bad network, DNS hiccup, GitHub blip) can never look like "the launcher does
            // nothing when I open it" - the loading card's status text/Réessayer button carries that
            // instead.
            SwingUtilities.invokeAndWait(() -> {
                FuryMcLauncher launcher = new FuryMcLauncher();
                launcher.setVisible(true);
                // Dev-only escape hatch for iterating on the main card's look without a working
                // network/being blocked by the update check: java -Dfurymc.skipUpdateCheck=true -jar ...
                if (Boolean.getBoolean("furymc.skipUpdateCheck")) {
                    Thread restore = new Thread(() -> {
                        launcher.restoreSession();
                        SwingUtilities.invokeLater(launcher::transitionToMain);
                    }, "furymc-session");
                    restore.setDaemon(true);
                    restore.start();
                } else {
                    launcher.startUpdateSequence();
                }
            });
        } catch (Exception e) {
            reportFatalError(e);
        }
    }

    private static void reportFatalError(Throwable e) {
        StringWriter trace = new StringWriter();
        e.printStackTrace(new PrintWriter(trace));
        String message = LocalDateTime.now() + "\n" + trace;

        try {
            Path logFile = new LauncherConfig().getInstallDir()
                .resolveSibling("launcher-error.log");
            Files.createDirectories(logFile.getParent());
            Files.writeString(
                logFile,
                message + "\n",
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
        } catch (Exception logFailure) {
            // Best effort - still show the dialog below even if we can't write the log file.
        }

        JOptionPane.showMessageDialog(
            null,
            "FuryMc Launcher n'a pas pu démarrer :\n\n" + e + "\n\nDétails dans launcher-error.log (%APPDATA%\\.furymc\\).",
            "Erreur FuryMc Launcher",
            JOptionPane.ERROR_MESSAGE);
    }
}
