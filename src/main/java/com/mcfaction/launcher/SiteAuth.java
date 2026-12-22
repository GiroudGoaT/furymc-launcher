package com.mcfaction.launcher;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Signs a player in with their account on the FuryMc website (Azuriom), through the site's own
 *  authentication API - three calls, all {@code POST <site>/api/auth/...} with a JSON body:
 *
 *  <pre>
 *  authenticate  { email (pseudo or e-mail), password [, code] }  ->  the account + an access token
 *  verify        { access_token }                                 ->  the account, if the token still stands
 *  logout        { access_token }                                 ->  the token is cancelled
 *  </pre>
 *
 *  <p>
 *  Nothing here keeps the password: it goes into one request and is gone. What the launcher keeps, and
 *  hands to the game, is the access token - the game shows it to the server, which asks the site whether
 *  it is good (see the FuryMcAuth plugin).
 *
 *  <p>
 *  Every method blocks on the network and never throws: what went wrong comes back as a {@link Result},
 *  already worded for the player. Call them off the event thread. */
public final class SiteAuth {

    public enum Status {
        /** Signed in: {@link Result#session} is set. */
        OK,
        /** The account has two-factor authentication on: ask for the 6-digit code and call again. */
        NEED_CODE,
        /** The site said no (wrong password, wrong code, expired token...). */
        REFUSED,
        /** The account exists but is banned. */
        BANNED,
        /** No answer from the site, or not one that makes sense. */
        UNREACHABLE
    }

    /** A signed-in account, as the site describes it. */
    public static final class Session {

        public final long id;
        public final String username;
        /** 32 hex digits, no dashes - the form the 1.7.10 client wants for {@code --uuid}. */
        public final String uuid;
        public final String token;

        public Session(long id, String username, String uuid, String token) {
            this.id = id;
            this.username = username;
            this.uuid = uuid;
            this.token = token;
        }
    }

    public static final class Result {

        public final Status status;
        public final Session session;
        /** What to tell the player (French); empty for {@link Status#OK}. */
        public final String message;

        private Result(Status status, Session session, String message) {
            this.status = status;
            this.session = session;
            this.message = message;
        }

        public boolean ok() {
            return status == Status.OK;
        }
    }

    public static final String MSG_BAD_LOGIN = "Pseudo ou mot de passe incorrect.";
    public static final String MSG_BAD_CODE = "Code incorrect ou expiré.";
    public static final String MSG_BANNED = "Ton compte est banni du serveur.";
    public static final String MSG_UNREACHABLE = "Le site ne répond pas. Réessaie dans un instant.";
    public static final String MSG_EXPIRED = "Ta session a expiré, reconnecte-toi.";
    public static final String MSG_TOO_MANY = "Trop de tentatives. Réessaie dans une minute.";
    public static final String MSG_UNAVAILABLE = "La connexion par le site est indisponible pour le moment.";
    public static final String MSG_INSECURE = "Adresse du site non sécurisée : connexion refusée.";
    public static final String MSG_BAD_NAME = "Le pseudo de ce compte ne peut pas servir en jeu.";

    private static final HttpClient CLIENT = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        // A redirect would carry the password to wherever it points: never followed.
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();

    private final String base;
    private final String userAgent;

    /** {@code siteUrl}: the site's address, e.g. {@code https://furymc.fr} (a trailing slash is fine). */
    public SiteAuth(String siteUrl, String userAgent) {
        String url = siteUrl == null ? "" : siteUrl.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        this.base = url;
        this.userAgent = userAgent;
    }

    public String siteUrl() {
        return base;
    }

    /** {@code code}: the two-factor code, or null on the first try. */
    public Result authenticate(String login, String password, String code) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("email", login);
        body.put("password", password);
        if (code != null && !code.isEmpty()) {
            body.put("code", code);
        }
        Reply reply = post("/api/auth/authenticate", body);
        if (reply.failure != null) {
            return reply.failure;
        }
        if ("pending".equals(reply.text("status")) && "2fa".equals(reply.text("reason"))) {
            return new Result(Status.NEED_CODE, null, "");
        }
        if (reply.http == 200 && !reply.text("access_token").isEmpty()) {
            return signedIn(reply, reply.text("access_token"));
        }
        String reason = reply.text("reason").toLowerCase(Locale.ROOT);
        if (reason.contains("ban")) {
            return new Result(Status.BANNED, null, MSG_BANNED);
        }
        if (reply.http == 429) {
            return new Result(Status.REFUSED, null, MSG_TOO_MANY);
        }
        if (reason.contains("2fa") || reason.contains("code")) {
            return new Result(Status.REFUSED, null, MSG_BAD_CODE);
        }
        if (reason.contains("credentials") || reply.http == 422 || reply.http == 401) {
            return new Result(Status.REFUSED, null, code != null && !code.isEmpty() ? MSG_BAD_CODE : MSG_BAD_LOGIN);
        }
        if ("error".equals(reply.text("status"))) {
            return new Result(Status.REFUSED, null, MSG_BAD_LOGIN);
        }
        return new Result(Status.UNREACHABLE, null, MSG_UNAVAILABLE);
    }

    /** Whether {@code token} is still a signed-in session, and whose. */
    public Result verify(String token) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("access_token", token);
        Reply reply = post("/api/auth/verify", body);
        if (reply.failure != null) {
            return reply.failure;
        }
        if (reply.http == 200 && !reply.text("username").isEmpty()) {
            return signedIn(reply, token);
        }
        if (reply.text("reason").toLowerCase(Locale.ROOT).contains("ban")) {
            return new Result(Status.BANNED, null, MSG_BANNED);
        }
        if (reply.http >= 400 && reply.http < 500 && reply.http != 404 && reply.http != 429 && !reply.fields.isEmpty()) {
            // (the site's own JSON refusal - not the error page of something standing in front of it)
            return new Result(Status.REFUSED, null, MSG_EXPIRED);
        }
        return new Result(Status.UNREACHABLE, null, MSG_UNAVAILABLE);
    }

    /** Cancels {@code token} on the site. Best effort: false if the site could not be told. */
    public boolean logout(String token) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("access_token", token);
        Reply reply = post("/api/auth/logout", body);
        return reply.failure == null && reply.http >= 200 && reply.http < 300;
    }

    private static Result signedIn(Reply reply, String token) {
        if (Boolean.TRUE.equals(reply.fields.get("banned"))) {
            return new Result(Status.BANNED, null, MSG_BANNED);
        }
        String username = reply.text("username");
        if (username.isEmpty()) {
            return new Result(Status.UNREACHABLE, null, MSG_UNAVAILABLE);
        }
        Object id = reply.fields.get("id");
        return new Result(
            Status.OK,
            new Session(id instanceof Double ? ((Double) id).longValue() : 0, username, gameUuid(reply.text("uuid"), username), token),
            "");
    }

    /** Whether the game can be started under {@code username}: 1 to 16 letters, digits or underscores,
     *  like any Minecraft name. An account of the website called anything else can't play as it is. */
    public static boolean playable(String username) {
        return username != null && username.matches("[A-Za-z0-9_]{1,16}");
    }

    /** The site's uuid for the account without its dashes, or - if it gives none that parses - the one
     *  an offline-mode server works out from the name. */
    static String gameUuid(String fromSite, String username) {
        UUID uuid;
        try {
            uuid = UUID.fromString(fromSite.trim());
        } catch (IllegalArgumentException e) {
            uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
        }
        return uuid.toString()
            .replace("-", "");
    }

    // ---- the network --------------------------------------------------------------------------

    /** What came back from one call: either {@code failure} (nothing usable), or the HTTP status and
     *  the fields of the JSON object in the body (empty if there was no body, as after a logout). */
    private static final class Reply {

        Result failure;
        int http;
        Map<String, Object> fields = new LinkedHashMap<>();

        String text(String field) {
            Object value = fields.get(field);
            return value instanceof String ? (String) value : "";
        }
    }

    private Reply post(String path, Map<String, String> body) {
        Reply reply = new Reply();
        URI uri;
        try {
            uri = URI.create(base + path);
        } catch (IllegalArgumentException e) {
            reply.failure = new Result(Status.UNREACHABLE, null, MSG_UNREACHABLE);
            return reply;
        }
        if (!secure(uri)) {
            reply.failure = new Result(Status.UNREACHABLE, null, MSG_INSECURE);
            return reply;
        }
        StringBuilder json = new StringBuilder("{");
        for (Map.Entry<String, String> field : body.entrySet()) {
            if (json.length() > 1) {
                json.append(',');
            }
            json.append(quote(field.getKey()))
                .append(':')
                .append(quote(field.getValue()));
        }
        json.append('}');
        HttpRequest request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(15))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .POST(HttpRequest.BodyPublishers.ofString(json.toString(), StandardCharsets.UTF_8))
            .build();
        try {
            HttpResponse<String> response =
                CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            reply.http = response.statusCode();
            String text = response.body() == null ? "" : response.body().trim();
            if (text.startsWith("{")) {
                Object parsed = new Reader(text).value();
                if (parsed instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> fields = (Map<String, Object>) parsed;
                    reply.fields = fields;
                }
            } else if (reply.http >= 500 || reply.http >= 300 && reply.http < 400) {
                reply.failure = new Result(Status.UNREACHABLE, null, MSG_UNREACHABLE);
            }
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
            reply.failure = new Result(Status.UNREACHABLE, null, MSG_UNREACHABLE);
        } catch (IOException | RuntimeException e) {
            // (RuntimeException: a body that isn't the JSON it claims to be)
            reply.failure = new Result(Status.UNREACHABLE, null, MSG_UNREACHABLE);
        }
        return reply;
    }

    /** The password only ever leaves over https - plain http is accepted for this very machine alone
     *  (the test bench's stand-in site). */
    private static boolean secure(URI uri) {
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if ("https".equalsIgnoreCase(scheme)) {
            return host != null;
        }
        return "http".equalsIgnoreCase(scheme) && ("localhost".equals(host) || "127.0.0.1".equals(host));
    }

    private static String quote(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') {
                out.append('\\')
                    .append(c);
            } else if (c < 0x20 || c == 0x7F || c == 0x2028 || c == 0x2029) {
                out.append(String.format("\\u%04x", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.append('"')
            .toString();
    }

    /** Just enough JSON to read the site's replies: objects come back as Map, arrays as List, numbers
     *  as Double, plus String, Boolean and null. Anything malformed is an IllegalArgumentException. */
    private static final class Reader {

        private final String text;
        private int at;
        private int depth;

        Reader(String text) {
            this.text = text;
        }

        Object value() {
            blanks();
            if (at >= text.length()) {
                throw new IllegalArgumentException("json");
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
            if (text.startsWith("true", at)) {
                at += 4;
                return Boolean.TRUE;
            }
            if (text.startsWith("false", at)) {
                at += 5;
                return Boolean.FALSE;
            }
            if (text.startsWith("null", at)) {
                at += 4;
                return null;
            }
            int start = at;
            while (at < text.length() && "+-.eE0123456789".indexOf(text.charAt(at)) >= 0) {
                at++;
            }
            if (at == start) {
                throw new IllegalArgumentException("json");
            }
            return Double.valueOf(text.substring(start, at));
        }

        private Map<String, Object> object() {
            enter();
            Map<String, Object> map = new LinkedHashMap<>();
            at++;
            blanks();
            if (peek() == '}') {
                at++;
                depth--;
                return map;
            }
            while (true) {
                blanks();
                String key = string();
                blanks();
                expect(':');
                map.put(key, value());
                blanks();
                if (peek() == ',') {
                    at++;
                    continue;
                }
                expect('}');
                depth--;
                return map;
            }
        }

        private List<Object> array() {
            enter();
            List<Object> list = new ArrayList<>();
            at++;
            blanks();
            if (peek() == ']') {
                at++;
                depth--;
                return list;
            }
            while (true) {
                list.add(value());
                blanks();
                if (peek() == ',') {
                    at++;
                    continue;
                }
                expect(']');
                depth--;
                return list;
            }
        }

        private String string() {
            expect('"');
            StringBuilder out = new StringBuilder();
            while (true) {
                if (at >= text.length()) {
                    throw new IllegalArgumentException("json");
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
                    throw new IllegalArgumentException("json");
                }
                char e = text.charAt(at++);
                switch (e) {
                    case 'n':
                        out.append('\n');
                        break;
                    case 't':
                        out.append('\t');
                        break;
                    case 'r':
                        out.append('\r');
                        break;
                    case 'b':
                        out.append('\b');
                        break;
                    case 'f':
                        out.append('\f');
                        break;
                    case 'u':
                        if (at + 4 > text.length()) {
                            throw new IllegalArgumentException("json");
                        }
                        out.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                        at += 4;
                        break;
                    default:
                        out.append(e);
                }
            }
        }

        private void enter() {
            if (++depth > 32) {
                throw new IllegalArgumentException("json");
            }
        }

        private char peek() {
            return at < text.length() ? text.charAt(at) : '\0';
        }

        private void expect(char c) {
            if (peek() != c) {
                throw new IllegalArgumentException("json");
            }
            at++;
        }

        private void blanks() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
                at++;
            }
        }
    }
}
